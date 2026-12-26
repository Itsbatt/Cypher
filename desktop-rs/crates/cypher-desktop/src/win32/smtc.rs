use cypher_core::models::Track;
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::Mutex;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SmtcCommand {
    Play,
    Pause,
    Next,
    Previous,
    Stop,
}

pub struct SmtcBridge {
    #[cfg(windows)]
    inner: Mutex<Option<WinRtSmtc>>,
    cmd_tx: Sender<SmtcCommand>,
    cmd_rx: Mutex<Receiver<SmtcCommand>>,
}

impl Default for SmtcBridge {
    fn default() -> Self {
        Self::new()
    }
}

impl SmtcBridge {
    pub fn new() -> Self {
        let (cmd_tx, cmd_rx) = mpsc::channel();
        Self {
            #[cfg(windows)]
            inner: Mutex::new(None),
            cmd_tx,
            cmd_rx: Mutex::new(cmd_rx),
        }
    }

    pub fn poll_command(&self) -> Option<SmtcCommand> {
        self.cmd_rx.lock().ok()?.try_recv().ok()
    }

    pub fn update(&self, track: Option<&Track>, playing: bool, cached_artwork: Option<&str>) {
        #[cfg(windows)]
        {
            let Ok(mut guard) = self.inner.lock() else {
                return;
            };
            if track.is_none() {
                if let Some(ref smtc) = *guard {
                    smtc.set_stopped();
                }
                return;
            }
            if guard.is_none() {
                *guard = WinRtSmtc::create(self.cmd_tx.clone()).ok();
            }
            if let (Some(smtc), Some(t)) = (guard.as_ref(), track) {
                smtc.update_metadata(t, playing, cached_artwork);
            }
        }
        #[cfg(not(windows))]
        {
            let _ = (track, playing, cached_artwork, &self.cmd_tx);
        }
    }
}

#[cfg(windows)]
struct WinRtSmtc {
    _player: windows::Media::Playback::MediaPlayer,
    controls: windows::Media::SystemMediaTransportControls,
}

#[cfg(windows)]
unsafe impl Send for WinRtSmtc {}

#[cfg(windows)]
impl WinRtSmtc {
    fn create(tx: Sender<SmtcCommand>) -> windows::core::Result<Self> {
        use windows::Foundation::TypedEventHandler;
        use windows::Media::Playback::MediaPlayer;
        use windows::Media::{
            SystemMediaTransportControls, SystemMediaTransportControlsButton,
            SystemMediaTransportControlsButtonPressedEventArgs,
        };

        let player = MediaPlayer::new()?;
        let cm = player.CommandManager()?;
        let _ = cm.SetIsEnabled(false);

        let controls = player.SystemMediaTransportControls()?;
        controls.SetIsEnabled(true)?;
        controls.SetIsPlayEnabled(true)?;
        controls.SetIsPauseEnabled(true)?;
        controls.SetIsNextEnabled(true)?;
        controls.SetIsPreviousEnabled(true)?;
        controls.SetIsStopEnabled(true)?;

        let handler = TypedEventHandler::<
            SystemMediaTransportControls,
            SystemMediaTransportControlsButtonPressedEventArgs,
        >::new(move |_, args| {
            if let Some(a) = args.as_ref() {
                if let Ok(btn) = a.Button() {
                    let cmd = match btn {
                        SystemMediaTransportControlsButton::Play => Some(SmtcCommand::Play),
                        SystemMediaTransportControlsButton::Pause => Some(SmtcCommand::Pause),
                        SystemMediaTransportControlsButton::Next => Some(SmtcCommand::Next),
                        SystemMediaTransportControlsButton::Previous => Some(SmtcCommand::Previous),
                        SystemMediaTransportControlsButton::Stop => Some(SmtcCommand::Stop),
                        _ => None,
                    };
                    if let Some(c) = cmd {
                        let _ = tx.send(c);
                    }
                }
            }
            Ok(())
        });
        controls.ButtonPressed(&handler)?;

        Ok(Self {
            _player: player,
            controls,
        })
    }

    fn set_stopped(&self) {
        use windows::Media::MediaPlaybackStatus;
        let _ = self
            .controls
            .SetPlaybackStatus(MediaPlaybackStatus::Stopped);
    }

    fn update_metadata(&self, track: &Track, playing: bool, cached_artwork: Option<&str>) {
        use windows::core::HSTRING;
        use windows::Media::{MediaPlaybackStatus, MediaPlaybackType};
        use windows::Storage::StorageFile;
        use windows::Storage::Streams::RandomAccessStreamReference;

        let status = if playing {
            MediaPlaybackStatus::Playing
        } else {
            MediaPlaybackStatus::Paused
        };
        let _ = self.controls.SetPlaybackStatus(status);

        if let Ok(updater) = self.controls.DisplayUpdater() {
            let _ = updater.SetType(MediaPlaybackType::Music);
            if let Ok(music) = updater.MusicProperties() {
                let _ = music.SetTitle(&HSTRING::from(&track.title));
                let _ = music.SetArtist(&HSTRING::from(&track.artist));
                let _ = music.SetAlbumTitle(&HSTRING::from(&track.album));
            }
            if let Some(art_path) = cached_artwork.filter(|p| std::path::Path::new(p).is_file()) {
                let win_path = art_path.replace('/', "\\");
                if let Ok(op) = StorageFile::GetFileFromPathAsync(&HSTRING::from(win_path)) {
                    if let Ok(file) = op.get() {
                        if let Ok(stream_ref) = RandomAccessStreamReference::CreateFromFile(&file) {
                            let _ = updater.SetThumbnail(&stream_ref);
                        }
                    }
                }
            }
            let _ = updater.Update();
        }
    }
}
