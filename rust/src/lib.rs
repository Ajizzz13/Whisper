use jni::objects::{GlobalRef, JClass, JString, JValue};
use jni::sys::{jboolean, jint, JNI_FALSE, JNI_TRUE};
use jni::{JNIEnv, JavaVM};
use log::{error, info, warn};
use serde::{Deserialize, Serialize};
use serde_json::json;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};
use tokio::runtime::Runtime;
use whatsapp_rust::download::DownloadLimits;
use whatsapp_rust::media::{
    audio_message, document_message, image_message, video_message, AudioOptions, DocumentOptions,
    ImageOptions, VideoOptions,
};
use whatsapp_rust::pair_code::PairCodeOptions;
use whatsapp_rust::prelude::*;
use whatsapp_rust::protobuf::MessageField;
use whatsapp_rust::upload::UploadOptions;
use whatsapp_rust::wacore::download::{Downloadable, MediaType};
use whatsapp_rust::wacore::types::presence::{ChatActivity, ReceiptType};
use whatsapp_rust::{
    GroupHierarchy, ProfilePictureLookup, ProfilePictureRequest, ProfilePictureTarget,
    ProfilePictureType, StatusSendOptions, SubgroupKind,
};

const MAX_UPLOAD_BYTES: u64 = 64 * 1024 * 1024;
const MAX_DOWNLOAD_BYTES: u64 = 64 * 1024 * 1024;
const PPS_BASE_URL: &str = "https://pps.whatsapp.net";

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

#[derive(Debug, Clone, Serialize, Deserialize)]
struct MediaDescriptor {
    kind: String,
    #[serde(default)]
    direct_path: String,
    #[serde(default)]
    static_url: String,
    #[serde(default)]
    media_key: String,
    #[serde(default)]
    file_sha256: String,
    #[serde(default)]
    file_enc_sha256: String,
    #[serde(default)]
    file_length: u64,
    #[serde(default)]
    mimetype: String,
    #[serde(default)]
    file_name: String,
    #[serde(default)]
    duration_secs: u32,
    #[serde(default)]
    is_animated: bool,
}

struct StoredMedia {
    direct_path: Option<String>,
    static_url: Option<String>,
    media_key: Option<Vec<u8>>,
    file_sha256: Option<Vec<u8>>,
    file_enc_sha256: Option<Vec<u8>>,
    file_length: Option<u64>,
    media_type: MediaType,
}

impl Downloadable for StoredMedia {
    fn direct_path(&self) -> Option<&str> {
        self.direct_path.as_deref()
    }

    fn media_key(&self) -> Option<&[u8]> {
        self.media_key.as_deref()
    }

    fn file_enc_sha256(&self) -> Option<&[u8]> {
        self.file_enc_sha256.as_deref()
    }

    fn file_sha256(&self) -> Option<&[u8]> {
        self.file_sha256.as_deref()
    }

    fn file_length(&self) -> Option<u64> {
        self.file_length
    }

    fn app_info(&self) -> MediaType {
        self.media_type
    }

    fn static_url(&self) -> Option<&str> {
        self.static_url.as_deref()
    }
}

fn hex_encode(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

fn hex_decode(s: &str) -> Option<Vec<u8>> {
    let trimmed = s.trim();
    if trimmed.is_empty() || trimmed.len() % 2 != 0 {
        return None;
    }
    let bytes = trimmed.as_bytes();
    let mut out = Vec::with_capacity(bytes.len() / 2);
    for pair in bytes.chunks_exact(2) {
        let hi = (pair[0] as char).to_digit(16)?;
        let lo = (pair[1] as char).to_digit(16)?;
        out.push(((hi << 4) | lo) as u8);
    }
    Some(out)
}

fn bare_jid(raw: &str) -> String {
    let trimmed = raw.trim();
    let (user_part, server_part) = match trimmed.split_once('@') {
        Some((u, s)) => (u, s),
        None => return trimmed.to_string(),
    };
    let clean_user = user_part.split(':').next().unwrap_or(user_part);
    format!("{clean_user}@{server_part}")
}

fn resolve_newsletter_pic_url(raw: Option<String>) -> String {
    let Some(s) = raw else {
        return String::new();
    };
    let trimmed = s.trim();
    if trimmed.is_empty() {
        String::new()
    } else if trimmed.starts_with("https://") || trimmed.starts_with("http://") {
        trimmed.to_string()
    } else if trimmed.starts_with('/') {
        format!("{PPS_BASE_URL}{trimmed}")
    } else {
        format!("{PPS_BASE_URL}/{trimmed}")
    }
}

fn classify_jid(jid: &str) -> &'static str {
    if jid.ends_with("@newsletter") {
        "channel"
    } else if jid.ends_with("@g.us") {
        "group"
    } else {
        "direct"
    }
}

fn encode_media_descriptor(desc: &MediaDescriptor) -> String {
    serde_json::to_string(desc).unwrap_or_default()
}

fn extract_message_payload(message: &wa::Message) -> (String, &'static str, String, u32) {
    let base = message.get_base_message();

    if let Some(img) = base.image_message.as_option() {
        let caption = img.caption.clone().unwrap_or_default();
        let body = if caption.is_empty() {
            "Foto".to_string()
        } else {
            caption
        };
        let meta = encode_media_descriptor(&MediaDescriptor {
            kind: "image".to_string(),
            direct_path: img.direct_path.clone().unwrap_or_default(),
            static_url: img.static_url.clone().unwrap_or_default(),
            media_key: img.media_key.as_deref().map(hex_encode).unwrap_or_default(),
            file_sha256: img.file_sha256.as_deref().map(hex_encode).unwrap_or_default(),
            file_enc_sha256: img
                .file_enc_sha256
                .as_deref()
                .map(hex_encode)
                .unwrap_or_default(),
            file_length: img.file_length.unwrap_or(0),
            mimetype: img
                .mimetype
                .clone()
                .unwrap_or_else(|| "image/jpeg".to_string()),
            file_name: String::new(),
            duration_secs: 0,
            is_animated: false,
        });
        return (body, "image", meta, 0);
    }

    if let Some(vid) = base.video_message.as_option() {
        let caption = vid.caption.clone().unwrap_or_default();
        let body = if caption.is_empty() {
            "Video".to_string()
        } else {
            caption
        };
        let meta = encode_media_descriptor(&MediaDescriptor {
            kind: "video".to_string(),
            direct_path: vid.direct_path.clone().unwrap_or_default(),
            static_url: vid.static_url.clone().unwrap_or_default(),
            media_key: vid.media_key.as_deref().map(hex_encode).unwrap_or_default(),
            file_sha256: vid.file_sha256.as_deref().map(hex_encode).unwrap_or_default(),
            file_enc_sha256: vid
                .file_enc_sha256
                .as_deref()
                .map(hex_encode)
                .unwrap_or_default(),
            file_length: vid.file_length.unwrap_or(0),
            mimetype: vid
                .mimetype
                .clone()
                .unwrap_or_else(|| "video/mp4".to_string()),
            file_name: String::new(),
            duration_secs: vid.seconds.unwrap_or(0),
            is_animated: false,
        });
        return (body, "video", meta, 0);
    }

    if let Some(st) = base.sticker_message.as_option() {
        let meta = encode_media_descriptor(&MediaDescriptor {
            kind: "sticker".to_string(),
            direct_path: st.direct_path.clone().unwrap_or_default(),
            static_url: String::new(),
            media_key: st.media_key.as_deref().map(hex_encode).unwrap_or_default(),
            file_sha256: st.file_sha256.as_deref().map(hex_encode).unwrap_or_default(),
            file_enc_sha256: st
                .file_enc_sha256
                .as_deref()
                .map(hex_encode)
                .unwrap_or_default(),
            file_length: st.file_length.unwrap_or(0),
            mimetype: st
                .mimetype
                .clone()
                .unwrap_or_else(|| "image/webp".to_string()),
            file_name: "stiker.webp".to_string(),
            duration_secs: 0,
            is_animated: st.is_animated.unwrap_or(false),
        });
        return ("Stiker".to_string(), "sticker", meta, 0);
    }

    if let Some(aud) = base.audio_message.as_option() {
        let body = if aud.ptt.unwrap_or(false) {
            "Pesan suara".to_string()
        } else {
            "Audio".to_string()
        };
        let meta = encode_media_descriptor(&MediaDescriptor {
            kind: "audio".to_string(),
            direct_path: aud.direct_path.clone().unwrap_or_default(),
            static_url: String::new(),
            media_key: aud.media_key.as_deref().map(hex_encode).unwrap_or_default(),
            file_sha256: aud.file_sha256.as_deref().map(hex_encode).unwrap_or_default(),
            file_enc_sha256: aud
                .file_enc_sha256
                .as_deref()
                .map(hex_encode)
                .unwrap_or_default(),
            file_length: aud.file_length.unwrap_or(0),
            mimetype: aud
                .mimetype
                .clone()
                .unwrap_or_else(|| "audio/ogg; codecs=opus".to_string()),
            file_name: String::new(),
            duration_secs: aud.seconds.unwrap_or(0),
            is_animated: false,
        });
        return (body, "audio", meta, 0);
    }

    if let Some(doc) = base.document_message.as_option() {
        let file_name = doc
            .file_name
            .clone()
            .filter(|s| !s.is_empty())
            .or_else(|| doc.title.clone().filter(|s| !s.is_empty()))
            .unwrap_or_else(|| "Dokumen".to_string());
        let caption = doc.caption.clone().unwrap_or_default();
        let body = if caption.is_empty() {
            file_name.clone()
        } else {
            caption
        };
        let meta = encode_media_descriptor(&MediaDescriptor {
            kind: "document".to_string(),
            direct_path: doc.direct_path.clone().unwrap_or_default(),
            static_url: String::new(),
            media_key: doc.media_key.as_deref().map(hex_encode).unwrap_or_default(),
            file_sha256: doc.file_sha256.as_deref().map(hex_encode).unwrap_or_default(),
            file_enc_sha256: doc
                .file_enc_sha256
                .as_deref()
                .map(hex_encode)
                .unwrap_or_default(),
            file_length: doc.file_length.unwrap_or(0),
            mimetype: doc
                .mimetype
                .clone()
                .unwrap_or_else(|| "application/octet-stream".to_string()),
            file_name,
            duration_secs: 0,
            is_animated: false,
        });
        return (body, "document", meta, 0);
    }

    if base.location_message.as_option().is_some() {
        return ("Lokasi".to_string(), "location", String::new(), 0);
    }

    if let Some(contact) = base.contact_message.as_option() {
        let label = contact
            .display_name
            .clone()
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| "Kontak".to_string());
        return (format!("Kontak: {label}"), "contact", String::new(), 0);
    }

    if let Some(ext) = base.extended_text_message.as_option() {
        let text = ext.text.clone().unwrap_or_default();
        if !text.is_empty() {
            return (text, "text", String::new(), ext.background_argb.unwrap_or(0));
        }
    }

    if let Some(text) = message.text_content() {
        return (text.to_string(), "text", String::new(), 0);
    }

    (String::new(), "unknown", String::new(), 0)
}

fn extract_context_info<'a>(message: &'a wa::Message) -> Option<&'a wa::ContextInfo> {
    let base = message.get_base_message();
    if let Some(ext) = base.extended_text_message.as_option() {
        if let Some(ctx) = ext.context_info.as_option() {
            return Some(ctx);
        }
    }
    if let Some(img) = base.image_message.as_option() {
        if let Some(ctx) = img.context_info.as_option() {
            return Some(ctx);
        }
    }
    if let Some(vid) = base.video_message.as_option() {
        if let Some(ctx) = vid.context_info.as_option() {
            return Some(ctx);
        }
    }
    if let Some(st) = base.sticker_message.as_option() {
        if let Some(ctx) = st.context_info.as_option() {
            return Some(ctx);
        }
    }
    if let Some(aud) = base.audio_message.as_option() {
        if let Some(ctx) = aud.context_info.as_option() {
            return Some(ctx);
        }
    }
    if let Some(doc) = base.document_message.as_option() {
        if let Some(ctx) = doc.context_info.as_option() {
            return Some(ctx);
        }
    }
    None
}

fn extract_message_context(message: &wa::Message) -> (String, String, String, Vec<String>) {
    let Some(ctx) = extract_context_info(message) else {
        return (String::new(), String::new(), String::new(), Vec::new());
    };
    let quoted_id = ctx.stanza_id.clone().unwrap_or_default();
    let quoted_sender = ctx
        .participant
        .as_deref()
        .map(bare_jid)
        .unwrap_or_default();
    let quoted_body = ctx
        .quoted_message
        .as_option()
        .map(|qm| extract_message_payload(qm).0)
        .unwrap_or_default();
    let mentions: Vec<String> = ctx
        .mentioned_jid
        .iter()
        .map(|s| bare_jid(s))
        .filter(|s| !s.is_empty())
        .collect();
    (quoted_id, quoted_sender, quoted_body, mentions)
}

async fn resolve_lid_to_pn(client: &Client, raw_jid: &str) -> String {
    let clean = bare_jid(raw_jid);
    if !clean.ends_with("@lid") {
        return if clean.ends_with("@s.whatsapp.net") {
            clean
        } else {
            String::new()
        };
    }
    let Ok(jid) = clean.parse::<Jid>() else {
        return String::new();
    };
    match client.get_lid_pn_entry(&jid).await {
        Ok(Some(entry)) if !entry.phone_number.is_empty() => {
            format!("{}@s.whatsapp.net", entry.phone_number)
        }
        _ => String::new(),
    }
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

async fn sync_all_metadata(client: Arc<Client>, bridge: CallbackBridge) {
    match client.groups().list_participating().await {
        Ok(groups) => {
            let mut batch = Vec::with_capacity(groups.len());
            for group in groups {
                let (category, is_community_parent, parent_jid, is_announcement) =
                    match &group.hierarchy {
                        GroupHierarchy::Standalone => ("group", false, String::new(), false),
                        GroupHierarchy::Community => ("community", true, String::new(), false),
                        GroupHierarchy::Subgroup { parent, kind } => (
                            "community",
                            false,
                            bare_jid(&parent.to_string()),
                            matches!(kind, SubgroupKind::Announcement),
                        ),
                        _ => ("group", false, String::new(), false),
                    };
                batch.push(json!({
                    "jid": bare_jid(&group.id.to_string()),
                    "name": group.subject.unwrap_or_default(),
                    "category": category,
                    "isCommunityParent": is_community_parent,
                    "parentJid": parent_jid,
                    "isAnnouncement": is_announcement,
                    "participantCount": group.participant_count.unwrap_or(0)
                }));
            }
            if !batch.is_empty() {
                bridge.emit(json!({
                    "type": "groups_meta",
                    "items": batch
                }));
            }
        }
        Err(err) => {
            warn!("failed to list participating groups: {err}");
        }
    }

    match client.newsletter().list_subscribed().await {
        Ok(channels) => {
            let mut batch = Vec::with_capacity(channels.len());
            for ch in channels {
                let avatar = resolve_newsletter_pic_url(ch.picture_url.or(ch.preview_url));
                batch.push(json!({
                    "jid": bare_jid(&ch.jid.to_string()),
                    "name": ch.name,
                    "description": ch.description.unwrap_or_default(),
                    "avatarUrl": avatar,
                    "subscriberCount": ch.subscriber_count
                }));
            }
            if !batch.is_empty() {
                bridge.emit(json!({
                    "type": "channels_meta",
                    "items": batch
                }));
            }
        }
        Err(err) => {
            warn!("failed to list subscribed channels: {err}");
        }
    }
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
                        "pn": client.pn().map(|j| bare_jid(&j.to_string())),
                        "lid": client.lid().map(|j| bare_jid(&j.to_string())),
                        "pushName": client.push_name()
                    }));
                    tokio::spawn(sync_all_metadata(client, b));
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
                    let (body, kind, media_meta, bg_argb) = extract_message_payload(&ctx.message);
                    if body.is_empty() && kind == "unknown" {
                        return;
                    }

                    let chat_raw = bare_jid(&ctx.info.source.chat.to_string());
                    let sender_raw = bare_jid(&ctx.info.source.sender.to_string());
                    let mut lid_mappings = Vec::new();

                    let mut sender_pn = ctx
                        .info
                        .source
                        .sender_alt
                        .as_ref()
                        .map(|j| bare_jid(&j.to_string()))
                        .filter(|s| s.ends_with("@s.whatsapp.net"))
                        .unwrap_or_default();

                    if sender_pn.is_empty() && sender_raw.ends_with("@s.whatsapp.net") {
                        sender_pn = sender_raw.clone();
                    }
                    if sender_pn.is_empty() && sender_raw.ends_with("@lid") {
                        let resolved = resolve_lid_to_pn(&ctx.client, &sender_raw).await;
                        if !resolved.is_empty() {
                            sender_pn = resolved;
                        }
                    }
                    if sender_raw.ends_with("@lid") && !sender_pn.is_empty() {
                        lid_mappings.push(json!({
                            "lid": sender_raw,
                            "pn": sender_pn
                        }));
                    }

                    if chat_raw.ends_with("@lid") {
                        let mut chat_pn = ctx
                            .info
                            .source
                            .recipient_alt
                            .as_ref()
                            .map(|j| bare_jid(&j.to_string()))
                            .filter(|s| s.ends_with("@s.whatsapp.net"))
                            .unwrap_or_default();
                        if chat_pn.is_empty() {
                            chat_pn = resolve_lid_to_pn(&ctx.client, &chat_raw).await;
                        }
                        if !chat_pn.is_empty() {
                            lid_mappings.push(json!({
                                "lid": chat_raw,
                                "pn": chat_pn
                            }));
                        }
                    }

                    if !lid_mappings.is_empty() {
                        b.emit(json!({
                            "type": "lid_pn_map",
                            "items": lid_mappings
                        }));
                    }

                    if chat_raw == "status@broadcast" {
                        b.emit(json!({
                            "type": "story",
                            "id": ctx.info.id.as_str(),
                            "senderJid": sender_raw,
                            "senderPn": sender_pn,
                            "isFromMe": ctx.info.source.is_from_me,
                            "pushName": ctx.info.push_name.to_string(),
                            "timestampMs": ctx.info.timestamp.as_millis(),
                            "body": body,
                            "kind": kind,
                            "mediaMeta": media_meta,
                            "bgArgb": bg_argb
                        }));
                        return;
                    }

                    let (quoted_id, quoted_sender, quoted_body, mentioned_jids) =
                        extract_message_context(&ctx.message);
                    let category = classify_jid(&chat_raw);
                    b.emit(json!({
                        "type": "message",
                        "id": ctx.info.id.as_str(),
                        "chatJid": chat_raw,
                        "category": category,
                        "senderJid": sender_raw,
                        "senderPn": sender_pn,
                        "isFromMe": ctx.info.source.is_from_me,
                        "isGroup": ctx.info.source.is_group,
                        "pushName": ctx.info.push_name.to_string(),
                        "timestampMs": ctx.info.timestamp.as_millis(),
                        "body": body,
                        "kind": kind,
                        "mediaMeta": media_meta,
                        "quotedId": quoted_id,
                        "quotedSenderJid": quoted_sender,
                        "quotedBody": quoted_body,
                        "mentionedJids": mentioned_jids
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
                                "id": bare_jid(&success.id.to_string()),
                                "lid": bare_jid(&success.lid.to_string())
                            }));
                        }
                        Event::Receipt(receipt) => {
                            let status = match &receipt.r#type {
                                ReceiptType::Read
                                | ReceiptType::ReadSelf
                                | ReceiptType::Played
                                | ReceiptType::PlayedSelf => "read",
                                ReceiptType::Delivered => "delivered",
                                ReceiptType::Sent | ReceiptType::Sender => "sent",
                                _ => return,
                            };
                            let ids: Vec<&str> =
                                receipt.message_ids.iter().map(|s| s.as_str()).collect();
                            b.emit(json!({
                                "type": "receipt",
                                "chatJid": bare_jid(&receipt.source.chat.to_string()),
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
                                "chatJid": bare_jid(&cp.source.chat.to_string()),
                                "senderJid": bare_jid(&cp.source.sender.to_string()),
                                "activity": activity
                            }));
                        }
                        Event::ContactUpdate(cu) => {
                            let full_name = cu.action.full_name.clone().unwrap_or_default();
                            let first_name = cu.action.first_name.clone().unwrap_or_default();
                            let name = if !full_name.is_empty() {
                                full_name
                            } else {
                                first_name
                            };
                            let pn = cu
                                .action
                                .pn_jid
                                .as_deref()
                                .map(bare_jid)
                                .filter(|s| s.ends_with("@s.whatsapp.net"))
                                .unwrap_or_default();
                            let lid = cu
                                .action
                                .lid_jid
                                .as_deref()
                                .map(bare_jid)
                                .filter(|s| s.ends_with("@lid"))
                                .unwrap_or_else(|| {
                                    let raw = bare_jid(&cu.jid.to_string());
                                    if raw.ends_with("@lid") {
                                        raw
                                    } else {
                                        String::new()
                                    }
                                });
                            if !lid.is_empty() && !pn.is_empty() {
                                b.emit(json!({
                                    "type": "lid_pn_map",
                                    "items": [{ "lid": lid, "pn": pn }]
                                }));
                            }
                            let target_jid = if !pn.is_empty() {
                                pn
                            } else {
                                bare_jid(&cu.jid.to_string())
                            };
                            if !name.is_empty() {
                                b.emit(json!({
                                    "type": "contacts_meta",
                                    "items": [{
                                        "jid": target_jid,
                                        "name": name,
                                        "pushName": ""
                                    }]
                                }));
                            }
                        }
                        Event::HistorySync(sync) => {
                            b.emit(json!({ "type": "history_sync" }));
                            let sync_cloned = sync.clone();
                            let hb = b.clone();
                            let _ = tokio::task::spawn_blocking(move || {
                                let Some(hs) = sync_cloned.get() else {
                                    return;
                                };

                                let mut lid_mappings = Vec::new();
                                for m in &hs.phone_number_to_lid_mappings {
                                    let pn = m.pn_jid.as_deref().map(bare_jid).unwrap_or_default();
                                    let lid = m.lid_jid.as_deref().map(bare_jid).unwrap_or_default();
                                    if lid.ends_with("@lid") && pn.ends_with("@s.whatsapp.net") {
                                        lid_mappings.push(json!({
                                            "lid": lid,
                                            "pn": pn
                                        }));
                                    }
                                }

                                let mut contacts = Vec::new();
                                for ic in &hs.inline_contacts {
                                    let pn = ic.pn_jid.as_deref().map(bare_jid).unwrap_or_default();
                                    let lid = ic.lid_jid.as_deref().map(bare_jid).unwrap_or_default();
                                    if lid.ends_with("@lid") && pn.ends_with("@s.whatsapp.net") {
                                        lid_mappings.push(json!({
                                            "lid": lid,
                                            "pn": pn
                                        }));
                                    }
                                    let full = ic.full_name.clone().unwrap_or_default();
                                    let first = ic.first_name.clone().unwrap_or_default();
                                    let name = if !full.is_empty() { full } else { first };
                                    let target = if !pn.is_empty() { pn } else { lid };
                                    if !target.is_empty() && !name.is_empty() {
                                        contacts.push(json!({
                                            "jid": target,
                                            "name": name,
                                            "pushName": ""
                                        }));
                                    }
                                }

                                for p in &hs.pushnames {
                                    let jid = p.id.as_deref().map(bare_jid).unwrap_or_default();
                                    let push_name = p.pushname.clone().unwrap_or_default();
                                    if !jid.is_empty() && !push_name.is_empty() {
                                        contacts.push(json!({
                                            "jid": jid,
                                            "name": "",
                                            "pushName": push_name
                                        }));
                                    }
                                }

                                let mut chats = Vec::new();
                                for conv in &hs.conversations {
                                    let jid = bare_jid(&conv.id);
                                    if jid.is_empty() || jid == "status@broadcast" {
                                        continue;
                                    }
                                    let conv_pn = conv
                                        .pn_jid
                                        .as_deref()
                                        .map(bare_jid)
                                        .filter(|s| s.ends_with("@s.whatsapp.net"))
                                        .unwrap_or_default();
                                    let conv_lid = conv
                                        .lid_jid
                                        .as_deref()
                                        .map(bare_jid)
                                        .filter(|s| s.ends_with("@lid"))
                                        .unwrap_or_default();
                                    if !conv_lid.is_empty() && !conv_pn.is_empty() {
                                        lid_mappings.push(json!({
                                            "lid": conv_lid,
                                            "pn": conv_pn
                                        }));
                                    } else if jid.ends_with("@lid") && !conv_pn.is_empty() {
                                        lid_mappings.push(json!({
                                            "lid": jid,
                                            "pn": conv_pn
                                        }));
                                    }

                                    let is_parent = conv.is_parent_group.unwrap_or(false);
                                    let parent_jid = conv
                                        .parent_group_id
                                        .as_deref()
                                        .map(bare_jid)
                                        .unwrap_or_default();
                                    let is_announcement = conv.is_default_subgroup.unwrap_or(false);
                                    let category = if jid.ends_with("@newsletter") {
                                        "channel"
                                    } else if is_parent || !parent_jid.is_empty() {
                                        "community"
                                    } else if jid.ends_with("@g.us") {
                                        "group"
                                    } else {
                                        "direct"
                                    };
                                    let name = conv
                                        .name
                                        .clone()
                                        .filter(|s| !s.is_empty())
                                        .or_else(|| {
                                            conv.display_name.clone().filter(|s| !s.is_empty())
                                        })
                                        .unwrap_or_default();
                                    let ts_secs = conv
                                        .last_msg_timestamp
                                        .or(conv.conversation_timestamp)
                                        .unwrap_or(0);
                                    chats.push(json!({
                                        "jid": jid,
                                        "name": name,
                                        "category": category,
                                        "isCommunityParent": is_parent,
                                        "parentJid": parent_jid,
                                        "isAnnouncement": is_announcement,
                                        "lastMsgAt": ts_secs.saturating_mul(1000),
                                        "unreadCount": conv.unread_count.unwrap_or(0)
                                    }));
                                }

                                if !lid_mappings.is_empty() {
                                    hb.emit(json!({
                                        "type": "lid_pn_map",
                                        "items": lid_mappings
                                    }));
                                }
                                if !contacts.is_empty() {
                                    hb.emit(json!({
                                        "type": "contacts_meta",
                                        "items": contacts
                                    }));
                                }
                                if !chats.is_empty() {
                                    hb.emit(json!({
                                        "type": "chats_meta",
                                        "items": chats
                                    }));
                                }

                                for status_info in &hs.status_v3_messages {
                                    let Some(msg) = status_info.message.as_option() else {
                                        continue;
                                    };
                                    let Some(key) = status_info.key.as_option() else {
                                        continue;
                                    };
                                    let id = key.id.clone().unwrap_or_default();
                                    if id.is_empty() {
                                        continue;
                                    }
                                    let (body, kind, media_meta, bg_argb) =
                                        extract_message_payload(msg);
                                    if body.is_empty() && kind == "unknown" {
                                        continue;
                                    }
                                    let participant = status_info
                                        .participant
                                        .clone()
                                        .or_else(|| key.participant.clone())
                                        .map(|s| bare_jid(&s))
                                        .unwrap_or_default();
                                    if participant.is_empty() {
                                        continue;
                                    }
                                    let sender_pn = if participant.ends_with("@s.whatsapp.net") {
                                        participant.clone()
                                    } else {
                                        String::new()
                                    };
                                    let ts_ms =
                                        status_info.message_timestamp.unwrap_or(0).saturating_mul(1000);
                                    hb.emit(json!({
                                        "type": "story",
                                        "id": id,
                                        "senderJid": participant,
                                        "senderPn": sender_pn,
                                        "isFromMe": key.from_me.unwrap_or(false),
                                        "pushName": status_info.push_name.clone().unwrap_or_default(),
                                        "timestampMs": ts_ms,
                                        "body": body,
                                        "kind": kind,
                                        "mediaMeta": media_meta,
                                        "bgArgb": bg_argb
                                    }));
                                }
                            });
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
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeSyncMetadata(
    _env: JNIEnv,
    _class: JClass,
) {
    let _ = with_client(|client, handle, bridge| {
        handle.spawn(sync_all_metadata(client, bridge));
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeResolveLid(
    mut env: JNIEnv,
    _class: JClass,
    lid_j: JString,
) {
    let Ok(lid_raw) = read_jstring(&mut env, lid_j) else {
        return;
    };
    let lid_clean = bare_jid(&lid_raw);
    if !lid_clean.ends_with("@lid") {
        return;
    }
    let _ = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            let pn = resolve_lid_to_pn(&client, &lid_clean).await;
            if !pn.is_empty() {
                bridge.emit(json!({
                    "type": "lid_pn_map",
                    "items": [{ "lid": lid_clean, "pn": pn }]
                }));
            }
        });
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeFetchAvatar(
    mut env: JNIEnv,
    _class: JClass,
    jid_str_j: JString,
    category_j: JString,
    is_community_parent: jboolean,
) {
    let Ok(jid_raw) = read_jstring(&mut env, jid_str_j) else {
        return;
    };
    let jid_str = bare_jid(&jid_raw);
    let category = read_jstring(&mut env, category_j).unwrap_or_else(|_| "direct".to_string());
    let is_parent = is_community_parent == JNI_TRUE;

    let _ = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            if category == "channel" || jid_str.ends_with("@newsletter") {
                return;
            }
            let Ok(jid) = jid_str.parse::<Jid>() else {
                return;
            };
            let target = if is_parent {
                ProfilePictureTarget::Community(&jid)
            } else if jid_str.ends_with("@g.us") {
                ProfilePictureTarget::Group(&jid)
            } else {
                ProfilePictureTarget::Contact(&jid)
            };
            let req = ProfilePictureRequest::new(target, ProfilePictureType::Preview);
            if let Ok(outcome) = client.pictures().lookup(req).await {
                if let ProfilePictureLookup::Found(pic) = outcome {
                    let url = resolve_newsletter_pic_url(Some(pic.url));
                    if !url.is_empty() {
                        bridge.emit(json!({
                            "type": "avatar",
                            "jid": jid_str,
                            "url": url
                        }));
                    }
                }
            }
        });
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeDownloadMedia(
    mut env: JNIEnv,
    _class: JClass,
    message_id_j: JString,
    meta_json_j: JString,
    dest_path_j: JString,
    is_story_j: jboolean,
) {
    let Ok(message_id) = read_jstring(&mut env, message_id_j) else {
        return;
    };
    let Ok(meta_json) = read_jstring(&mut env, meta_json_j) else {
        return;
    };
    let Ok(dest_path) = read_jstring(&mut env, dest_path_j) else {
        return;
    };
    let is_story = is_story_j == JNI_TRUE;

    let _ = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            let desc: MediaDescriptor = match serde_json::from_str(&meta_json) {
                Ok(d) => d,
                Err(e) => {
                    bridge.emit(json!({
                        "type": "media_error",
                        "messageId": message_id,
                        "error": format!("Metadata media tidak valid: {e}"),
                        "isStory": is_story
                    }));
                    return;
                }
            };

            if desc.file_length > MAX_DOWNLOAD_BYTES {
                bridge.emit(json!({
                    "type": "media_error",
                    "messageId": message_id,
                    "error": "Ukuran media melebihi batas 64 MB",
                    "isStory": is_story
                }));
                return;
            }

            let media_type = match desc.kind.as_str() {
                "image" => MediaType::Image,
                "video" => MediaType::Video,
                "sticker" => MediaType::Sticker,
                "audio" => MediaType::Audio,
                _ => MediaType::Document,
            };

            let stored = StoredMedia {
                direct_path: Some(desc.direct_path).filter(|s| !s.is_empty()),
                static_url: Some(desc.static_url).filter(|s| !s.is_empty()),
                media_key: hex_decode(&desc.media_key),
                file_sha256: hex_decode(&desc.file_sha256),
                file_enc_sha256: hex_decode(&desc.file_enc_sha256),
                file_length: if desc.file_length > 0 {
                    Some(desc.file_length)
                } else {
                    None
                },
                media_type,
            };

            // Use default limits because the non-streaming ureq HTTP adapter rejects bounded limits pre-flight.
            match client.download(&stored, DownloadLimits::default()).await {
                Ok(bytes) => {
                    if bytes.len() as u64 > MAX_DOWNLOAD_BYTES {
                        bridge.emit(json!({
                            "type": "media_error",
                            "messageId": message_id,
                            "error": "Ukuran media melebihi batas 64 MB",
                            "isStory": is_story
                        }));
                        return;
                    }
                    let dest = PathBuf::from(&dest_path);
                    let write_res = tokio::task::spawn_blocking(move || -> Result<(), String> {
                        if let Some(parent) = dest.parent() {
                            std::fs::create_dir_all(parent)
                                .map_err(|e| format!("gagal membuat folder: {e}"))?;
                        }
                        let tmp = dest.with_extension("tmp");
                        std::fs::write(&tmp, &bytes)
                            .map_err(|e| format!("gagal menulis file: {e}"))?;
                        std::fs::rename(&tmp, &dest)
                            .map_err(|e| format!("gagal menyimpan file: {e}"))?;
                        Ok(())
                    })
                    .await;

                    match write_res {
                        Ok(Ok(())) => {
                            bridge.emit(json!({
                                "type": "media_ready",
                                "messageId": message_id,
                                "path": dest_path,
                                "isStory": is_story
                            }));
                        }
                        Ok(Err(err)) => {
                            bridge.emit(json!({
                                "type": "media_error",
                                "messageId": message_id,
                                "error": err,
                                "isStory": is_story
                            }));
                        }
                        Err(err) => {
                            bridge.emit(json!({
                                "type": "media_error",
                                "messageId": message_id,
                                "error": format!("gagal menyimpan file: {err}"),
                                "isStory": is_story
                            }));
                        }
                    }
                }
                Err(err) => {
                    bridge.emit(json!({
                        "type": "media_error",
                        "messageId": message_id,
                        "error": err.to_string(),
                        "isStory": is_story
                    }));
                }
            }
        });
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeSendMedia(
    mut env: JNIEnv,
    _class: JClass,
    chat_jid_j: JString,
    local_id_j: JString,
    kind_j: JString,
    file_path_j: JString,
    mime_type_j: JString,
    file_name_j: JString,
    caption_j: JString,
    thumb_path_j: JString,
    duration_secs: jint,
) {
    let Ok(chat_raw) = read_jstring(&mut env, chat_jid_j) else {
        return;
    };
    let Ok(local_id) = read_jstring(&mut env, local_id_j) else {
        return;
    };
    let Ok(kind) = read_jstring(&mut env, kind_j) else {
        return;
    };
    let Ok(file_path) = read_jstring(&mut env, file_path_j) else {
        return;
    };
    let mime_type = read_jstring(&mut env, mime_type_j).unwrap_or_default();
    let file_name = read_jstring(&mut env, file_name_j).unwrap_or_default();
    let caption = read_jstring(&mut env, caption_j).unwrap_or_default();
    let thumb_path = read_jstring(&mut env, thumb_path_j).unwrap_or_default();
    let dur = duration_secs.max(0) as u32;
    let chat_jid = bare_jid(&chat_raw);

    let _ = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            let jid = match chat_jid.parse::<Jid>() {
                Ok(j) => j,
                Err(e) => {
                    bridge.emit(json!({
                        "type": "send_error",
                        "localId": local_id,
                        "chatJid": chat_jid,
                        "error": format!("JID tidak valid: {e}")
                    }));
                    return;
                }
            };

            let fp = PathBuf::from(&file_path);
            let tp = if thumb_path.is_empty() {
                None
            } else {
                Some(PathBuf::from(&thumb_path))
            };
            let io_res = tokio::task::spawn_blocking(move || -> Result<(Vec<u8>, Option<Vec<u8>>), String> {
                let meta = std::fs::metadata(&fp)
                    .map_err(|e| format!("Gagal membaca file: {e}"))?;
                if meta.len() == 0 {
                    return Err("File kosong".to_string());
                }
                if meta.len() > MAX_UPLOAD_BYTES {
                    return Err("Ukuran file melebihi batas 64 MB".to_string());
                }
                let data = std::fs::read(&fp)
                    .map_err(|e| format!("Gagal memuat file: {e}"))?;
                let thumb = tp.and_then(|p| std::fs::read(p).ok()).filter(|b| !b.is_empty());
                Ok((data, thumb))
            })
            .await;

            let (data, thumb) = match io_res {
                Ok(Ok(pair)) => pair,
                Ok(Err(err)) => {
                    bridge.emit(json!({
                        "type": "send_error",
                        "localId": local_id,
                        "chatJid": chat_jid,
                        "error": err
                    }));
                    return;
                }
                Err(err) => {
                    bridge.emit(json!({
                        "type": "send_error",
                        "localId": local_id,
                        "chatJid": chat_jid,
                        "error": format!("Gagal membaca file: {err}")
                    }));
                    return;
                }
            };

            let media_type = match kind.as_str() {
                "image" => MediaType::Image,
                "video" => MediaType::Video,
                "sticker" => MediaType::Sticker,
                "audio" => MediaType::Audio,
                _ => MediaType::Document,
            };

            let upload = match client.upload(data, media_type, UploadOptions::default()).await {
                Ok(u) => u,
                Err(err) => {
                    bridge.emit(json!({
                        "type": "send_error",
                        "localId": local_id,
                        "chatJid": chat_jid,
                        "error": err.to_string()
                    }));
                    return;
                }
            };

            let msg = match kind.as_str() {
                "image" => {
                    let mut opts = ImageOptions::default()
                        .with_mimetype(if mime_type.is_empty() {
                            "image/jpeg".to_string()
                        } else {
                            mime_type
                        });
                    if !caption.is_empty() {
                        opts = opts.with_caption(caption);
                    }
                    if let Some(t) = thumb {
                        opts = opts.with_jpeg_thumbnail(t);
                    }
                    image_message(upload, opts)
                }
                "video" => {
                    let mut opts = VideoOptions::default()
                        .with_mimetype(if mime_type.is_empty() {
                            "video/mp4".to_string()
                        } else {
                            mime_type
                        })
                        .with_duration_seconds(dur);
                    if !caption.is_empty() {
                        opts = opts.with_caption(caption);
                    }
                    if let Some(t) = thumb {
                        opts = opts.with_jpeg_thumbnail(t);
                    }
                    video_message(upload, opts)
                }
                "audio" => {
                    let opts = AudioOptions::default()
                        .with_mimetype(if mime_type.is_empty() {
                            "audio/mp4".to_string()
                        } else {
                            mime_type
                        })
                        .with_duration_seconds(dur)
                        .with_ptt(false);
                    audio_message(upload, opts)
                }
                "sticker" => {
                    let mut sticker = wa::message::StickerMessage::default();
                    sticker.url = Some(upload.url);
                    sticker.direct_path = Some(upload.direct_path);
                    sticker.media_key = Some(upload.media_key.to_vec());
                    sticker.file_sha256 = Some(upload.file_sha256.to_vec());
                    sticker.file_enc_sha256 = Some(upload.file_enc_sha256.to_vec());
                    sticker.file_length = Some(upload.file_length);
                    sticker.media_key_timestamp = Some(upload.media_key_timestamp);
                    sticker.mimetype = Some("image/webp".to_string());
                    sticker.width = Some(512);
                    sticker.height = Some(512);
                    sticker.is_animated = Some(false);
                    let mut m = wa::Message::default();
                    m.sticker_message = MessageField::some(sticker);
                    m
                }
                _ => {
                    let fallback_name = Path::new(&file_path)
                        .file_name()
                        .and_then(|s| s.to_str())
                        .unwrap_or("dokumen")
                        .to_string();
                    let name = if file_name.is_empty() {
                        fallback_name
                    } else {
                        file_name
                    };
                    let mut opts = DocumentOptions::default()
                        .with_mimetype(if mime_type.is_empty() {
                            "application/octet-stream".to_string()
                        } else {
                            mime_type
                        })
                        .with_file_name(name.clone())
                        .with_title(name);
                    if !caption.is_empty() {
                        opts = opts.with_caption(caption);
                    }
                    document_message(upload, opts)
                }
            };

            match client.send_message(jid, msg).await {
                Ok(sent) => {
                    bridge.emit(json!({
                        "type": "send_ok",
                        "localId": local_id,
                        "messageId": sent.message_id.as_str(),
                        "chatJid": chat_jid
                    }));
                }
                Err(err) => {
                    bridge.emit(json!({
                        "type": "send_error",
                        "localId": local_id,
                        "chatJid": chat_jid,
                        "error": err.to_string()
                    }));
                }
            }
        });
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_whisper_messenger_bridge_WhisperNative_nativeSendStatusText(
    mut env: JNIEnv,
    _class: JClass,
    local_id_j: JString,
    text_j: JString,
    bg_argb: jint,
    recipients_json_j: JString,
) {
    let Ok(local_id) = read_jstring(&mut env, local_id_j) else {
        return;
    };
    let Ok(text) = read_jstring(&mut env, text_j) else {
        return;
    };
    let recipients_json = read_jstring(&mut env, recipients_json_j).unwrap_or_default();
    let raw_recipients: Vec<String> = serde_json::from_str(&recipients_json).unwrap_or_default();
    let recipients: Vec<Jid> = raw_recipients
        .into_iter()
        .filter_map(|s| bare_jid(&s).parse::<Jid>().ok())
        .collect();

    let _ = with_client(|client, handle, bridge| {
        handle.spawn(async move {
            let font = wa::message::extended_text_message::FontType::SYSTEM;
            match client
                .status()
                .send_text(&text, bg_argb as u32, font, &recipients, StatusSendOptions::default())
                .await
            {
                Ok(sent) => {
                    bridge.emit(json!({
                        "type": "status_send_ok",
                        "localId": local_id,
                        "messageId": sent.message_id.as_str()
                    }));
                }
                Err(err) => {
                    bridge.emit(json!({
                        "type": "status_send_error",
                        "localId": local_id,
                        "error": err.to_string()
                    }));
                }
            }
        });
    });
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
    quoted_id_j: JString,
    quoted_sender_j: JString,
    quoted_text_j: JString,
    mentioned_jids_json_j: JString,
) {
    let jid_str = match read_jstring(&mut env, chat_jid) {
        Ok(s) => bare_jid(&s),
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
    let quoted_id = read_jstring(&mut env, quoted_id_j).unwrap_or_default();
    let quoted_sender = read_jstring(&mut env, quoted_sender_j)
        .map(|s| bare_jid(&s))
        .unwrap_or_default();
    let quoted_text = read_jstring(&mut env, quoted_text_j).unwrap_or_default();
    let mentioned_raw = read_jstring(&mut env, mentioned_jids_json_j).unwrap_or_default();
    let mentioned_jids: Vec<String> = serde_json::from_str::<Vec<String>>(&mentioned_raw)
        .unwrap_or_default()
        .into_iter()
        .map(|s| bare_jid(&s))
        .filter(|s| !s.is_empty())
        .collect();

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

            let send_res = if !quoted_id.is_empty() || !mentioned_jids.is_empty() {
                let mut ctx = wa::ContextInfo::default();
                if !quoted_id.is_empty() {
                    ctx.stanza_id = Some(quoted_id);
                    if !quoted_sender.is_empty() {
                        ctx.participant = Some(quoted_sender);
                    }
                    let mut quoted_msg = wa::Message::default();
                    quoted_msg.conversation = Some(quoted_text);
                    ctx.quoted_message = MessageField::some(quoted_msg);
                }
                if !mentioned_jids.is_empty() {
                    ctx.mentioned_jid = mentioned_jids;
                }
                let mut ext = wa::message::ExtendedTextMessage::default();
                ext.text = Some(body);
                ext.context_info = MessageField::some(ctx);
                let mut msg = wa::Message::default();
                msg.extended_text_message = MessageField::some(ext);
                client.send_message(jid, msg).await
            } else {
                client.send_text(jid, body).await
            };

            match send_res {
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
        Ok(s) => bare_jid(&s),
        Err(_) => return,
    };
    let sender_str = read_jstring(&mut env, sender_jid)
        .map(|s| bare_jid(&s))
        .unwrap_or_default();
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
                pn: client.pn().map(|j| bare_jid(&j.to_string())),
                lid: client.lid().map(|j| bare_jid(&j.to_string())),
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
