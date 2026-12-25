use jni::objects::{GlobalRef, JClass, JString, JValue};
use jni::sys::{jboolean, JNI_FALSE, JNI_TRUE};
use jni::{JNIEnv, JavaVM};
use log::{error, info, warn};
use serde::Serialize;
use serde_json::json;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};
use tokio::runtime::Runtime;
use whatsapp_rust::pair_code::PairCodeOptions;
use whatsapp_rust::prelude::*;
use whatsapp_rust::wacore::types::presence::{ChatActivity, ReceiptType};

struct EngineState {
    runtime: Runtime,
    client: Option<Arc<Client>>,
    bot_handle: Option<BotHandle>,
    jvm: Arc<JavaVM>,
    callback: GlobalRef,
}

static ENGINE: OnceLock<Mutex<Option<EngineState>>> = OnceLock::new();

fn engine_slot() -> &'static Mutex<Option<EngineState>> {
    ENGINE.get_or_init(|| Mutex::new(None))
}

#[derive(Clone)]
struct CallbackBridge {
    jvm: Arc<JavaVM>,
    callback: GlobalRef,
}

impl CallbackBridge {
    fn emit(&self, payload: serde_json::Value) {
        let json_str = match serde_json::to_string(&payload) {
            Ok(s) => s,
            Err(e) => {
                error!("failed to serialize event: {e}");
                return;
            }
        };

        let mut env = match self.jvm.attach_current_thread_as_daemon() {
            Ok(env) => env,
            Err(e) => {
                error!("failed to attach JVM thread: {e}");
                return;
            }
        };

        let jmsg = match env.new_string(&json_str) {
            Ok(s) => s,
            Err(e) => {
                error!("failed to allocate JNI string: {e}");
                return;
            }
        };

        if let Err(e) = env.call_method(
            self.callback.as_obj(),
            "onNativeEvent",
            "(Ljava/lang/String;)V",
            &[JValue::Object(&jmsg)],
        ) {
            error!("callback invocation failed: {e}");
            let _ = env.exception_clear();
        }
    }
}

#[derive(Serialize)]
struct SelfInfo {
    connected: bool,
    pn: Option<String>,
    lid: Option<String>,
    #[serde(rename = "pushName")]
    push_name: String,
}

fn extract_message_body(message: &wa::Message) -> (String, &'static str) {
    if let Some(text) = message.text_content() {
        return (text.to_string(), "text");
    }

    let base = message.get_base_message();
    if let Some(img) = base.image_message.as_option() {
        let caption = img.caption.clone().unwrap_or_default();
        let body = if caption.is_empty() {
            "Foto".to_string()
        } else {
            caption
        };
        return (body, "image");
    }
    if let Some(vid) = base.video_message.as_option() {
        let caption = vid.caption.clone().unwrap_or_default();
        let body = if caption.is_empty() {
            "Video".to_string()
        } else {
            caption
        };
        return (body, "video");
    }
    if base.audio_message.as_option().is_some() {
        return ("Pesan suara".to_string(), "audio");
    }
    if let Some(doc) = base.document_message.as_option() {
        let name = doc
            .file_name
            .clone()
            .or_else(|| doc.title.clone())
            .unwrap_or_else(|| "Dokumen".to_string());
        return (name, "document");
    }
    if base.sticker_message.as_option().is_some() {
        return ("Stiker".to_string(), "sticker");
    }
    if base.location_message.as_option().is_some() {
        return ("Lokasi".to_string(), "location");
    }

    (String::new(), "unknown")
}

fn read_jstring(env: &mut JNIEnv, input: JString) -> Result<String, String> {
    env.get_string(&input)
        .map(|s| s.into())
        .map_err(|e| format!("invalid JNI string: {e}"))
}

fn return_jstring<'local>(env: &mut JNIEnv<'local>, value: &str) -> JString<'local> {
    env.new_string(value)
        .unwrap_or_else(|_| env.new_string("").expect("empty string allocation"))
}

fn with_client<F>(f: F) -> Result<(), String>
where
    F: FnOnce(Arc<Client>, tokio::runtime::Handle, CallbackBridge),
{
    let guard = engine_slot()
        .lock()
        .map_err(|_| "engine mutex poisoned".to_string())?;
    let state = guard
        .as_ref()
        .ok_or_else(|| "engine not initialized".to_string())?;
    let client = state
        .client
        .clone()
        .ok_or_else(|| "client not ready".to_string())?;
    let handle = state.runtime.handle().clone();
    let bridge = CallbackBridge {
        jvm: Arc::clone(&state.jvm),
        callback: state.callback.clone(),
    };
    drop(guard);
    f(client, handle, bridge);
    Ok(())
}

fn init_logger() {
    let _ = std::panic::catch_unwind(|| {
        android_logger::init_once(
            android_logger::Config::default()
                .with_max_level(log::LevelFilter::Info)
                .with_tag("WhisperRust"),
        );
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
    callback: jni::objects::JObject,
) -> jboolean {
    init_logger();

    let dir = match read_jstring(&mut env, data_dir) {
        Ok(d) => d,
        Err(e) => {
            error!("{e}");
            return JNI_FALSE;
        }
    };

    let jvm = match env.get_java_vm() {
        Ok(vm) => Arc::new(vm),
        Err(e) => {
            error!("failed to capture JavaVM: {e}");
            return JNI_FALSE;
        }
    };

    let global_cb = match env.new_global_ref(callback) {
        Ok(g) => g,
        Err(e) => {
            error!("failed to create GlobalRef for callback: {e}");
            return JNI_FALSE;
        }
    };

    // Replace any existing engine session cleanly so foreground service restarts stay idempotent.
    if let Ok(mut guard) = engine_slot().lock() {
        if let Some(prev) = guard.take() {
            if let Some(handle) = prev.bot_handle {
                let _ = prev.runtime.block_on(async { handle.shutdown().await });
            }
        }
    }

    let runtime = match tokio::runtime::Builder::new_multi_thread()
        .worker_threads(2)
        .enable_all()
        .thread_name("whisper-tokio")
        .build()
    {
        Ok(rt) => rt,
        Err(e) => {
            error!("failed to build tokio runtime: {e}");
            return JNI_FALSE;
        }
    };

    let bridge = CallbackBridge {
        jvm: Arc::clone(&jvm),
        callback: global_cb.clone(),
    };

    let db_path = PathBuf::from(&dir).join("whatsapp.db");
    let db_str = db_path.to_string_lossy().to_string();

    bridge.emit(json!({
        "type": "status",
        "state": "connecting",
        "message": "Menghubungkan ke core Whisper"
    }));

    let build_result: Result<(Arc<Client>, BotHandle), String> = runtime.block_on(async {
        let store = SqliteStore::open(&db_str)
            .await
            .map_err(|e| format!("sqlite open failed: {e}"))?;

        let qr_bridge = bridge.clone();
        let pair_bridge = bridge.clone();
        let pair_err_bridge = bridge.clone();
        let connected_bridge = bridge.clone();
        let logout_bridge = bridge.clone();
        let msg_bridge = bridge.clone();
        let event_bridge = bridge.clone();

        let bot = Bot::builder()
            .with_backend(store)
            .on_qr_code(move |code, timeout| {
                let b = qr_bridge.clone();
                async move {
                    b.emit(json!({
                        "type": "qr",
                        "code": code,
                        "timeoutSecs": timeout.as_secs()
                    }));
                }
            })
            .on_pair_code(move |code, timeout| {
                let b = pair_bridge.clone();
                async move {
                    b.emit(json!({
                        "type": "pair_code",
                        "code": code,
                        "timeoutSecs": timeout.as_secs()
                    }));
                }
            })
            .on_pair_code_error(move |err, _client| {
                let b = pair_err_bridge.clone();
                async move {
                    b.emit(json!({
                        "type": "pair_code_error",
                        "error": err.error
                    }));
                }
            })
            .on_connected(move |client| {
                let b = connected_bridge.clone();
                async move {
                    info!("whatsapp-rust connected");
                    b.emit(json!({
                        "type": "connected",
                        "pn": client.pn().map(|j| j.to_string()),
                        "lid": client.lid().map(|j| j.to_string()),
                        "pushName": client.push_name()
                    }));
                }
            })
            .on_logged_out(move |info| {
                let b = logout_bridge.clone();
                async move {
                    warn!("whatsapp-rust logged out: {:?}", info.reason);
                    b.emit(json!({
                        "type": "logged_out",
                        "reason": format!("{:?}", info.reason)
                    }));
                }
            })
            .on_message(move |ctx| {
                let b = msg_bridge.clone();
                async move {
                    let (body, kind) = extract_message_body(&ctx.message);
                    if body.is_empty() && kind == "unknown" {
                        return;
                    }
                    b.emit(json!({
                        "type": "message",
                        "id": ctx.info.id.as_str(),
                        "chatJid": ctx.info.source.chat.to_string(),
                        "senderJid": ctx.info.source.sender.to_string(),
                        "isFromMe": ctx.info.source.is_from_me,
                        "isGroup": ctx.info.source.is_group,
                        "pushName": ctx.info.push_name.to_string(),
                        "timestampMs": ctx.info.timestamp.as_millis(),
                        "body": body,
                        "kind": kind
                    }));
                }
            })
            .on_event(move |event, _client| {
                let b = event_bridge.clone();
                async move {
                    match &*event {
                        Event::Disconnected(_) => {
                            b.emit(json!({
                                "type": "status",
                                "state": "disconnected",
                                "message": "Koneksi terputus"
                            }));
                        }
                        Event::PairSuccess(success) => {
                            b.emit(json!({
                                "type": "pair_success",
                                "id": success.id.to_string(),
                                "lid": success.lid.to_string()
                            }));
                        }
                        Event::Receipt(receipt) => {
                            let status = match &receipt.r#type {
                                ReceiptType::Read | ReceiptType::ReadSelf | ReceiptType::Played | ReceiptType::PlayedSelf => "read",
                                ReceiptType::Delivered => "delivered",
                                ReceiptType::Sent | ReceiptType::Sender => "sent",
                                _ => return,
                            };
                            let ids: Vec<&str> = receipt.message_ids.iter().map(|s| s.as_str()).collect();
                            b.emit(json!({
                                "type": "receipt",
                                "chatJid": receipt.source.chat.to_string(),
                                "status": status,
                                "messageIds": ids
                            }));
                        }
                        Event::ChatPresence(cp) => {
                            let activity = match cp.state {
                                ChatActivity::Typing => "typing",
                                ChatActivity::RecordingAudio => "recording",
                                ChatActivity::Idle => "idle",
                                _ => "idle",
                            };
                            b.emit(json!({
                                "type": "presence",
                                "chatJid": cp.source.chat.to_string(),
                                "senderJid": cp.source.sender.to_string(),
                                "activity": activity
                            }));
                        }
                        Event::HistorySync(_) => {
                            b.emit(json!({
                                "type": "history_sync"
                            }));
                        }
                        _ => {}
                    }
                }
            })
            .build()
            .await
            .map_err(|e| format!("bot build failed: {e}"))?;

        let client = bot.client();
        let handle = bot.spawn();
        Ok((client, handle))
    });

    match build_result {
        Ok((client, handle)) => {
            if let Ok(mut guard) = engine_slot().lock() {
                *guard = Some(EngineState {
                    runtime,
                    client: Some(client),
                    bot_handle: Some(handle),
                    jvm,
                    callback: global_cb,
                });
            }
            JNI_TRUE
        }
        Err(err) => {
            error!("{err}");
            bridge.emit(json!({
                "type": "error",
                "message": err
            }));
            JNI_FALSE
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeRequestPairCode(
    mut env: JNIEnv,
    _class: JClass,
    phone_number: JString,
) {
    let raw = match read_jstring(&mut env, phone_number) {
        Ok(s) => s,
        Err(e) => {
            error!("{e}");
            return;
        }
    };
    let digits: String = raw.chars().filter(|c| c.is_ascii_digit()).collect();

    let _ = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            let options = PairCodeOptions {
                phone_number: digits,
                show_push_notification: true,
                custom_code: None,
                platform_id: None,
                display_os: None,
            };
            match client.pair_with_code(options).await {
                Ok(code) => {
                    bridge.emit(json!({
                        "type": "pair_code",
                        "code": code,
                        "timeoutSecs": 160
                    }));
                }
                Err(err) => {
                    bridge.emit(json!({
                        "type": "pair_code_error",
                        "error": err.to_string()
                    }));
                }
            }
        });
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeSendText(
    mut env: JNIEnv,
    _class: JClass,
    chat_jid: JString,
    local_id: JString,
    text: JString,
) {
    let jid_str = match read_jstring(&mut env, chat_jid) {
        Ok(s) => s,
        Err(e) => {
            error!("{e}");
            return;
        }
    };
    let client_local_id = match read_jstring(&mut env, local_id) {
        Ok(s) => s,
        Err(e) => {
            error!("{e}");
            return;
        }
    };
    let body = match read_jstring(&mut env, text) {
        Ok(s) => s,
        Err(e) => {
            error!("{e}");
            return;
        }
    };

    let res = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            let jid = match jid_str.parse::<Jid>() {
                Ok(j) => j,
                Err(e) => {
                    bridge.emit(json!({
                        "type": "send_error",
                        "localId": client_local_id,
                        "chatJid": jid_str,
                        "error": format!("JID tidak valid: {e}")
                    }));
                    return;
                }
            };

            match client.send_text(jid, body).await {
                Ok(sent) => {
                    bridge.emit(json!({
                        "type": "send_ok",
                        "localId": client_local_id,
                        "messageId": sent.message_id.as_str(),
                        "chatJid": jid_str
                    }));
                }
                Err(err) => {
                    bridge.emit(json!({
                        "type": "send_error",
                        "localId": client_local_id,
                        "chatJid": jid_str,
                        "error": err.to_string()
                    }));
                }
            }
        });
    });

    if let Err(err) = res {
        error!("send failed before spawn: {err}");
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeMarkRead(
    mut env: JNIEnv,
    _class: JClass,
    chat_jid: JString,
    sender_jid: JString,
    message_ids_json: JString,
) {
    let chat_str = match read_jstring(&mut env, chat_jid) {
        Ok(s) => s,
        Err(_) => return,
    };
    let sender_str = read_jstring(&mut env, sender_jid).unwrap_or_default();
    let ids_str = match read_jstring(&mut env, message_ids_json) {
        Ok(s) => s,
        Err(_) => return,
    };

    let ids: Vec<String> = serde_json::from_str(&ids_str).unwrap_or_default();
    if ids.is_empty() {
        return;
    }

    let _ = with_client(|client, handle, _bridge| {
        handle.spawn(async move {
            let Ok(chat) = chat_str.parse::<Jid>() else {
                return;
            };
            let sender = if sender_str.is_empty() {
                None
            } else {
                sender_str.parse::<Jid>().ok()
            };
            let refs: Vec<&str> = ids.iter().map(|s| s.as_str()).collect();
            let _ = client.mark_as_read(&chat, sender.as_ref(), &refs).await;
        });
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeLogout(
    _env: JNIEnv,
    _class: JClass,
) {
    let _ = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            let _ = client.logout().await;
            bridge.emit(json!({
                "type": "logged_out",
                "reason": "user_logout"
            }));
        });
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeShutdown(
    _env: JNIEnv,
    _class: JClass,
) {
    if let Ok(mut guard) = engine_slot().lock() {
        if let Some(state) = guard.take() {
            if let Some(handle) = state.bot_handle {
                let _ = state.runtime.block_on(async { handle.shutdown().await });
            }
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeGetSelfInfo<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> JString<'local> {
    let info = match engine_slot().lock() {
        Ok(guard) => match guard.as_ref().and_then(|s| s.client.as_ref()) {
            Some(client) => SelfInfo {
                connected: client.pn().is_some(),
                pn: client.pn().map(|j| j.to_string()),
                lid: client.lid().map(|j| j.to_string()),
                push_name: client.push_name(),
            },
            None => SelfInfo {
                connected: false,
                pn: None,
                lid: None,
                push_name: String::new(),
            },
        },
        Err(_) => SelfInfo {
            connected: false,
            pn: None,
            lid: None,
            push_name: String::new(),
        },
    };

    let serialized = serde_json::to_string(&info).unwrap_or_else(|_| "{}".to_string());
    return_jstring(&mut env, &serialized)
}
