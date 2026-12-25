# Whisper Design Direction

Reading this as: companion Android messaging client for WhatsApp users who want a lightweight second client, in a calm utility language modeled after familiar WhatsApp and Telegram ergonomics, dial `ENERGY 1 / RHYTHM 1 / MOTION 1`.

## Identity & Icon (3 Colors Maximum)

App name: **Whisper** (`app.whisper.messenger`).

The launcher icon is a custom geometric `W` monogram built from intersecting diagonal chisel strokes, not a system font and not a speech-bubble cliché. It uses strictly 3 flat colors:

- `#0F1F1E` (Deep Slate Ink): adaptive icon background. Chosen over bright green so the second WhatsApp app stays immediately distinguishable in the Android app drawer.
- `#F4F7F5` (Crisp Paper): outer left and right ribbon strokes of the `W`. High contrast against `#0F1F1E` keeps the monogram readable at 48dp.
- `#16A37A` (Whisper Jade): interlocking center peak and inner diagonal fold. Connects visually to messaging familiarity while staying restrained.

Source files: `assets/whisper-icon.svg` and `android/app/src/main/res/drawable/ic_launcher_*.xml`.

## App Palette

Neutrals stay clean; active brand palette uses 1 core color plus light/dark surface tones.

| Role | Light mode | Dark mode | Purpose |
| --- | --- | --- | --- |
| Canvas | `#F7F8F7` | `#0E1615` | Main list and chat backdrop |
| Surface | `#FFFFFF` | `#162220` | Top bar, dialogs, incoming message bubble, composer |
| Primary ink | `#14211F` | `#EEF3F1` | Titles, message text, sender names |
| Secondary ink | `#51625F` | `#9FB1AD` | Timestamps, previews, helper copy (AA contrast) |
| Divider | `#DDE3E0` | `#243431` | Hairline row separators |
| Primary accent | `#0D7A5C` | `#2CC498` | FAB, primary buttons, unread badge, active tab indicator |
| On accent | `#FFFFFF` | `#09211A` | Text/icons over accent surfaces |
| Outgoing bubble | `#DCF2EA` | `#173B32` | Clear sender distinction matching WhatsApp/Telegram |
| Error | `#B3261E` | `#F2B8B5` | Connection failures and validation messages |

Both light and dark modes work through an explicit theme selector (Ikuti Sistem, Terang, Gelap) inside Settings.

## Typography & Spacing

- Font family: Android system sans-serif for instant load, crisp Indonesian glyph metrics, and zero bundled font weight bloat.
- Timestamps and unread badges use tabular numerals (`tnum`) so rows align vertically while messages arrive.
- Base spacing grid: 4dp increments; 16dp horizontal padding on list rows and headers; minimum 48dp touch target on every button, icon action, and row tap area.
- Bubble radius: 14dp with a tighter 4dp corner on the sender side to mimic natural speech grouping without excessive pill rounding everywhere.

## Structural Choices

- Familiar two-level layout: Chat List (`Daftar Chat`) -> Conversation (`Ruang Chat`), plus initial Pairing (`Tautkan Perangkat`) when no session exists.
- No fake demo chats, fabricated statistics, or placeholder avatars. Empty states explain what to do next and link directly to the real action.
- Navigation contains only real screens: pairing, chat list, conversation, new chat dialog, and settings sheet.
- Every interactive control triggers real JNI calls into `oxidezap/whatsapp-rust` or persists to Room/DataStore.
- Motion stays at dial 1: standard press ripples, smooth theme/dialog transitions, and animated progress indicators only during active network pairing or sending.
