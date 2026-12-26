pub mod downloads;

pub use downloads::{DownloadItem, DownloadManager, DownloadStatus};

use serde::{Deserialize, Serialize};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::thread;

#[derive(Debug, Clone)]
pub enum WebViewCommand {
    Load { video_id: String, title: String },
    Play,
    Pause,
    Seek(f64),
    SetVolume(u8),
    ShowFloating(bool),
    Close,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(tag = "type", rename_all = "camelCase")]
pub enum WebViewEvent {
    Ready,
    Progress {
        #[serde(rename = "positionMs")]
        position_ms: i64,
        #[serde(rename = "durationMs")]
        duration_ms: i64,
        playing: bool,
    },
    Ended,
    Error {
        code: i32,
        message: String,
    },
    Closed,
}

/// On-demand auxiliary Win32/WebView2 host window for YouTube IFrame playback.
///
/// Mirrors `YouTubeWindow.kt`: never embedded inside `iced`'s widget tree; instantiated only
/// when YouTube playback is requested and destroyed/suspended when returning to local playback.
pub struct YouTubeWebViewHost {
    open: Arc<AtomicBool>,
    cmd_tx: Mutex<Option<Sender<WebViewCommand>>>,
    ev_rx: Mutex<Receiver<WebViewEvent>>,
    ev_tx: Sender<WebViewEvent>,
}

impl Default for YouTubeWebViewHost {
    fn default() -> Self {
        Self::new()
    }
}

impl YouTubeWebViewHost {
    pub fn new() -> Self {
        let (ev_tx, ev_rx) = mpsc::channel();
        Self {
            open: Arc::new(AtomicBool::new(false)),
            cmd_tx: Mutex::new(None),
            ev_rx: Mutex::new(ev_rx),
            ev_tx,
        }
    }

    pub fn is_open(&self) -> bool {
        self.open.load(Ordering::Acquire)
    }

    pub fn poll_event(&self) -> Option<WebViewEvent> {
        self.ev_rx.lock().ok()?.try_recv().ok()
    }

    pub fn open_and_play(&self, video_id: &str, title: &str) {
        if !self.is_open() {
            self.spawn_window(video_id.to_string(), title.to_string());
        } else {
            self.send(WebViewCommand::Load {
                video_id: video_id.to_string(),
                title: title.to_string(),
            });
        }
    }

    pub fn send(&self, cmd: WebViewCommand) {
        if let Ok(guard) = self.cmd_tx.lock() {
            if let Some(ref tx) = *guard {
                let _ = tx.send(cmd);
            }
        }
    }

    pub fn close(&self) {
        self.send(WebViewCommand::Close);
        if let Ok(mut guard) = self.cmd_tx.lock() {
            *guard = None;
        }
        self.open.store(false, Ordering::Release);
    }

    fn spawn_window(&self, initial_video_id: String, initial_title: String) {
        let (cmd_tx, cmd_rx) = mpsc::channel::<WebViewCommand>();
        if let Ok(mut guard) = self.cmd_tx.lock() {
            *guard = Some(cmd_tx);
        }
        self.open.store(true, Ordering::Release);

        let open_flag = Arc::clone(&self.open);
        let ev_tx = self.ev_tx.clone();

        thread::Builder::new()
            .name("cypher-youtube-wv2".into())
            .spawn(move || {
                #[cfg(windows)]
                run_webview2_thread(initial_video_id, initial_title, cmd_rx, ev_tx, open_flag);
                #[cfg(not(windows))]
                {
                    let _ = (initial_video_id, initial_title, cmd_rx, ev_tx);
                    open_flag.store(false, Ordering::Release);
                }
            })
            .ok();
    }
}

impl Drop for YouTubeWebViewHost {
    fn drop(&mut self) {
        self.close();
    }
}

#[cfg(windows)]
fn run_webview2_thread(
    initial_video_id: String,
    initial_title: String,
    cmd_rx: Receiver<WebViewCommand>,
    ev_tx: Sender<WebViewEvent>,
    open_flag: Arc<AtomicBool>,
) {
    use tao::dpi::{LogicalPosition, LogicalSize};
    use tao::event::{Event, WindowEvent};
    use tao::event_loop::{ControlFlow, EventLoopBuilder};
    use tao::platform::run_return::EventLoopExtRunReturn;
    use tao::platform::windows::EventLoopBuilderExtWindows;
    use tao::window::WindowBuilder;
    use wry::WebViewBuilder;

    let mut event_loop = EventLoopBuilder::<()>::with_user_event()
        .with_any_thread(true)
        .build();

    let Ok(window) = WindowBuilder::new()
        .with_title(format!("YouTube · {initial_title}"))
        .with_inner_size(LogicalSize::new(640.0, 360.0))
        .with_position(LogicalPosition::new(-10000.0, -10000.0))
        .with_decorations(false)
        .with_visible(false)
        .build(&event_loop)
    else {
        open_flag.store(false, Ordering::Release);
        let _ = ev_tx.send(WebViewEvent::Error {
            code: -1,
            message: "No se pudo crear la ventana auxiliar de WebView2".into(),
        });
        return;
    };

    let ipc_tx = ev_tx.clone();
    let html = player_html(&initial_video_id);
    let Ok(webview) = WebViewBuilder::new()
        .with_html(&html)
        .with_ipc_handler(move |req| {
            if let Ok(ev) = serde_json::from_str::<WebViewEvent>(req.body()) {
                let _ = ipc_tx.send(ev);
            }
        })
        .build(&window)
    else {
        open_flag.store(false, Ordering::Release);
        let _ = ev_tx.send(WebViewEvent::Error {
            code: -2,
            message: "WebView2 Runtime no disponible".into(),
        });
        return;
    };

    let open_inner = Arc::clone(&open_flag);
    event_loop.run_return(move |event, _, control_flow| {
        *control_flow = ControlFlow::WaitUntil(
            std::time::Instant::now() + std::time::Duration::from_millis(50),
        );

        while let Ok(cmd) = cmd_rx.try_recv() {
            match cmd {
                WebViewCommand::Load { video_id, title } => {
                    window.set_title(&format!("YouTube · {title}"));
                    let js = format!(
                        "if(window.cypherLoad){{window.cypherLoad({});}}",
                        serde_json::to_string(&video_id).unwrap_or_else(|_| "\"\"".into())
                    );
                    let _ = webview.evaluate_script(&js);
                }
                WebViewCommand::Play => {
                    let _ = webview.evaluate_script("if(window.cypherPlay)window.cypherPlay();");
                }
                WebViewCommand::Pause => {
                    let _ = webview.evaluate_script("if(window.cypherPause)window.cypherPause();");
                }
                WebViewCommand::Seek(secs) => {
                    let _ = webview.evaluate_script(&format!(
                        "if(window.cypherSeek)window.cypherSeek({secs});"
                    ));
                }
                WebViewCommand::SetVolume(vol) => {
                    let v = vol.min(100);
                    let _ = webview.evaluate_script(&format!(
                        "if(window.cypherVol)window.cypherVol({v});"
                    ));
                }
                WebViewCommand::ShowFloating(show) => {
                    if show {
                        window.set_decorations(true);
                        window.set_outer_position(LogicalPosition::new(120.0, 120.0));
                        window.set_visible(true);
                    } else {
                        window.set_visible(false);
                        window.set_decorations(false);
                        window.set_outer_position(LogicalPosition::new(-10000.0, -10000.0));
                    }
                }
                WebViewCommand::Close => {
                    let _ = webview.evaluate_script("if(window.cypherPause)window.cypherPause();");
                    open_inner.store(false, Ordering::Release);
                    let _ = ev_tx.send(WebViewEvent::Closed);
                    *control_flow = ControlFlow::Exit;
                    return;
                }
            }
        }

        if let Event::WindowEvent {
            event: WindowEvent::CloseRequested,
            ..
        } = event
        {
            window.set_visible(false);
            window.set_outer_position(LogicalPosition::new(-10000.0, -10000.0));
        }
    });

    open_flag.store(false, Ordering::Release);
}

pub fn player_html(video_id: &str) -> String {
    let safe_id = serde_json::to_string(video_id).unwrap_or_else(|_| "\"\"".into());
    format!(
        r#"<!DOCTYPE html>
<html>
<head><meta charset="utf-8"><style>html,body,#player{{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}}</style></head>
<body>
<div id="player"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
let player=null;
let pendingId={safe_id};
function send(obj){{if(window.ipc)window.ipc.postMessage(JSON.stringify(obj));}}
function onYouTubeIframeAPIReady(){{
  player=new YT.Player('player',{{
    width:'640',height:'360',videoId:pendingId,
    playerVars:{{autoplay:1,controls:1,rel:0,playsinline:1}},
    events:{{
      onReady:()=>{{send({{type:'ready'}});player.playVideo();}},
      onStateChange:(e)=>{{
        if(e.data===0)send({{type:'ended'}});
      }},
      onError:(e)=>send({{type:'error',code:e.data||-1,message:'YouTube IFrame error '+(e.data||'')}})
    }}
  }});
}}
setInterval(()=>{{
  if(!player||typeof player.getCurrentTime!=='function')return;
  const st=player.getPlayerState?player.getPlayerState():-1;
  send({{
    type:'progress',
    positionMs:Math.round((player.getCurrentTime()||0)*1000),
    durationMs:Math.round((player.getDuration()||0)*1000),
    playing:st===1
  }});
}},500);
window.cypherLoad=(id)=>{{pendingId=id;if(player&&player.loadVideoById)player.loadVideoById(id);}};
window.cypherPlay=()=>{{if(player&&player.playVideo)player.playVideo();}};
window.cypherPause=()=>{{if(player&&player.pauseVideo)player.pauseVideo();}};
window.cypherSeek=(s)=>{{if(player&&player.seekTo)player.seekTo(s,true);}};
window.cypherVol=(v)=>{{if(player&&player.setVolume)player.setVolume(v);}};
</script>
</body>
</html>"#
    )
}
