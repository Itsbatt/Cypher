use crate::storage::Storage;
use axum::extract::{Query, State};
use axum::response::Html;
use axum::routing::get;
use axum::Router;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use base64::Engine;
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::net::TcpListener;
use tokio::sync::oneshot;
use uuid::Uuid;

pub const DEFAULT_CLIENT_ID: &str =
    "764777457932-goan61rtqc8g3u6t7o7if2pdm6pkkc97.apps.googleusercontent.com";
pub const SCOPE: &str = "openid email https://www.googleapis.com/auth/youtube.readonly";
const AUTH_ENDPOINT: &str = "https://accounts.google.com/o/oauth2/v2/auth";
const TOKEN_ENDPOINT: &str = "https://oauth2.googleapis.com/token";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct OAuthTokens {
    pub access_token: String,
    pub expires_at: i64,
    pub email: Option<String>,
    pub subject: Option<String>,
    pub refresh_token: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct YouTubePlaylistSummary {
    pub id: String,
    pub title: String,
    pub item_count: usize,
    pub thumbnail: Option<String>,
}

pub struct YouTubeOAuth {
    pub client_id: String,
    pub secret: Option<String>,
    pub token_endpoint: String,
    pub auth_endpoint: String,
}

impl Default for YouTubeOAuth {
    fn default() -> Self {
        Self::new()
    }
}

impl YouTubeOAuth {
    pub fn new() -> Self {
        let token_endpoint = std::env::var("CYPHER_GOOGLE_TOKEN_ENDPOINT")
            .ok()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| TOKEN_ENDPOINT.to_string());
        Self {
            client_id: DEFAULT_CLIENT_ID.to_string(),
            secret: Self::desktop_client_secret(),
            token_endpoint,
            auth_endpoint: AUTH_ENDPOINT.to_string(),
        }
    }

    pub fn secret_file() -> PathBuf {
        Storage::data_dir().join("desktop-client-secret.txt")
    }

    pub fn desktop_client_secret() -> Option<String> {
        if let Ok(env) = std::env::var("CYPHER_DESKTOP_CLIENT_SECRET") {
            let trimmed = env.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
        fs::read_to_string(Self::secret_file())
            .ok()
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
    }

    pub fn save_desktop_client_secret(value: &str) -> bool {
        let clean = value.trim();
        if clean.is_empty() {
            return false;
        }
        let path = Self::secret_file();
        if let Some(parent) = path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        fs::write(path, clean).is_ok()
    }

    pub fn pkce_challenge(verifier: &str) -> String {
        let mut hasher = Sha256::new();
        hasher.update(verifier.as_bytes());
        URL_SAFE_NO_PAD.encode(hasher.finalize())
    }

    pub async fn sign_in<F>(
        &self,
        timeout: Duration,
        open_browser: F,
    ) -> Result<OAuthTokens, String>
    where
        F: FnOnce(&str) -> Result<(), String>,
    {
        let verifier = format!("{}{}", Uuid::new_v4().simple(), Uuid::new_v4().simple());
        let challenge = Self::pkce_challenge(&verifier);
        let state_token = Uuid::new_v4().simple().to_string();

        let listener = TcpListener::bind("127.0.0.1:0")
            .await
            .map_err(|e| format!("No se pudo abrir el servidor loopback OAuth: {e}"))?;
        let port = listener
            .local_addr()
            .map_err(|e| e.to_string())?
            .port();
        let redirect = format!("http://127.0.0.1:{port}/oauth2callback");

        let (code_tx, code_rx) = oneshot::channel::<Result<String, String>>();
        let (stop_tx, stop_rx) = oneshot::channel::<()>();

        type CodeSender = Arc<Mutex<Option<oneshot::Sender<Result<String, String>>>>>;
        #[derive(Clone)]
        struct CbState {
            expected_state: String,
            tx: CodeSender,
        }

        let cb_state = CbState {
            expected_state: state_token.clone(),
            tx: Arc::new(Mutex::new(Some(code_tx))),
        };

        let app = Router::new()
            .route(
                "/oauth2callback",
                get(
                    |State(st): State<CbState>, Query(params): Query<HashMap<String, String>>| async move {
                        let body = if params.get("state").map(|s| s.as_str())
                            != Some(st.expected_state.as_str())
                        {
                            "Estado inválido. Puedes cerrar esta pestaña.".to_string()
                        } else if let Some(err) = params.get("error") {
                            if let Ok(mut g) = st.tx.lock() {
                                if let Some(tx) = g.take() {
                                    let _ = tx.send(Err(format!("Google devolvió: {err}")));
                                }
                            }
                            format!("Google devolvió: {err}")
                        } else if let Some(code) = params.get("code") {
                            if let Ok(mut g) = st.tx.lock() {
                                if let Some(tx) = g.take() {
                                    let _ = tx.send(Ok(code.clone()));
                                }
                            }
                            "Listo. Cypher Desktop ya puede leer tus playlists; puedes cerrar esta pestaña."
                                .to_string()
                        } else {
                            "Falta el código de autorización.".to_string()
                        };
                        Html(format!(
                            "<html><body style='font-family:sans-serif;background:#0D0B11;color:#F7F5FA'><p style='padding:40px'>{body}</p></body></html>"
                        ))
                    },
                ),
            )
            .with_state(cb_state);

        tokio::spawn(async move {
            let _ = axum::serve(listener, app)
                .with_graceful_shutdown(async move {
                    let _ = stop_rx.await;
                })
                .await;
        });

        let auth_url = format!(
            "{}?client_id={}&redirect_uri={}&response_type=code&scope={}&access_type=offline&include_granted_scopes=true&code_challenge={}&code_challenge_method=S256&state={}&prompt=select_account",
            self.auth_endpoint,
            urlencoding::encode(&self.client_id),
            urlencoding::encode(&redirect),
            urlencoding::encode(SCOPE),
            urlencoding::encode(&challenge),
            urlencoding::encode(&state_token)
        );

        open_browser(&auth_url)?;

        let code = match tokio::time::timeout(timeout, code_rx).await {
            Ok(Ok(Ok(c))) => c,
            Ok(Ok(Err(e))) => {
                let _ = stop_tx.send(());
                return Err(e);
            }
            _ => {
                let _ = stop_tx.send(());
                return Err("Tiempo de espera agotado esperando la autorización de Google.".into());
            }
        };
        let _ = stop_tx.send(());
        self.exchange_code(&code, &verifier, &redirect, None).await
    }

    pub async fn exchange_code(
        &self,
        code: &str,
        verifier: &str,
        redirect: &str,
        previous_refresh: Option<String>,
    ) -> Result<OAuthTokens, String> {
        let mut form = vec![
            ("client_id", self.client_id.as_str()),
            ("code", code),
            ("code_verifier", verifier),
            ("grant_type", "authorization_code"),
            ("redirect_uri", redirect),
        ];
        if let Some(ref sec) = self.secret {
            form.push(("client_secret", sec.as_str()));
        }

        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(30))
            .build()
            .map_err(|e| e.to_string())?;
        let resp = client
            .post(&self.token_endpoint)
            .form(&form)
            .send()
            .await
            .map_err(|e| e.to_string())?;
        let status = resp.status().as_u16();
        let raw = resp.text().await.unwrap_or_default();
        if !(200..300).contains(&status) {
            return Err(Self::oauth_failure_message(status, &raw));
        }
        let body: Value = serde_json::from_str(&raw).map_err(|e| e.to_string())?;
        let access_token = body
            .get("access_token")
            .and_then(|v| v.as_str())
            .ok_or_else(|| "Google no devolvió un token de acceso.".to_string())?
            .to_string();
        let expires_in = body
            .get("expires_in")
            .and_then(|v| v.as_i64())
            .unwrap_or(3600);
        let now_ms = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);
        let (email, subject) = body
            .get("id_token")
            .and_then(|v| v.as_str())
            .map(decode_jwt_claims)
            .unwrap_or((None, None));
        let refresh_token = body
            .get("refresh_token")
            .and_then(|v| v.as_str())
            .map(String::from)
            .or(previous_refresh);

        Ok(OAuthTokens {
            access_token,
            expires_at: now_ms + expires_in * 1000,
            email,
            subject,
            refresh_token,
        })
    }

    pub async fn refresh(&self, tokens: &OAuthTokens) -> Option<OAuthTokens> {
        let rt = tokens
            .refresh_token
            .as_deref()
            .filter(|s| !s.trim().is_empty())?;
        let mut form = vec![
            ("client_id", self.client_id.as_str()),
            ("refresh_token", rt),
            ("grant_type", "refresh_token"),
        ];
        if let Some(ref sec) = self.secret {
            form.push(("client_secret", sec.as_str()));
        }
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(30))
            .build()
            .ok()?;
        let resp = client.post(&self.token_endpoint).form(&form).send().await.ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let body: Value = resp.json().await.ok()?;
        let access_token = body.get("access_token")?.as_str()?.to_string();
        let expires_in = body
            .get("expires_in")
            .and_then(|v| v.as_i64())
            .unwrap_or(3600);
        let now_ms = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);
        Some(OAuthTokens {
            access_token,
            expires_at: now_ms + expires_in * 1000,
            email: tokens.email.clone(),
            subject: tokens.subject.clone(),
            refresh_token: body
                .get("refresh_token")
                .and_then(|v| v.as_str())
                .map(String::from)
                .or_else(|| Some(rt.to_string())),
        })
    }

    pub fn oauth_failure_message(status: u16, raw: &str) -> String {
        let lower = raw.to_lowercase();
        let hint = if lower.contains("client_secret") {
            "Google exige el client secret del cliente OAuth Desktop en el intercambio. Pega el secreto en Ajustes o define CYPHER_DESKTOP_CLIENT_SECRET."
        } else if lower.contains("invalid_grant") {
            "El código de autorización ya se usó o caducó. Vuelve a conectar la cuenta."
        } else if lower.contains("redirect_uri_mismatch") {
            "El cliente OAuth no admite la redirección de loopback de este equipo."
        } else if lower.contains("invalid_client") {
            "Google no reconoce el cliente Desktop configurado en Cypher."
        } else if lower.contains("access_denied") {
            "No se concedió el permiso de lectura de YouTube."
        } else {
            "Revisa el cliente OAuth de Desktop y su configuración."
        };
        let snippet: String = raw.chars().take(160).collect();
        format!("Google rechazó el intercambio ({status}) [{snippet}]. {hint}")
    }
}

fn decode_jwt_claims(id_token: &str) -> (Option<String>, Option<String>) {
    let Some(payload) = id_token.split('.').nth(1) else {
        return (None, None);
    };
    let Ok(bytes) = URL_SAFE_NO_PAD.decode(payload.trim_end_matches('=')) else {
        return (None, None);
    };
    let Ok(val) = serde_json::from_slice::<Value>(&bytes) else {
        return (None, None);
    };
    let email = val.get("email").and_then(|v| v.as_str()).map(String::from);
    let sub = val.get("sub").and_then(|v| v.as_str()).map(String::from);
    (email, sub)
}

pub struct YouTubeDataClient;

impl YouTubeDataClient {
    pub async fn fetch_user_playlists(access_token: &str) -> Result<Vec<YouTubePlaylistSummary>, String> {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(15))
            .build()
            .map_err(|e| e.to_string())?;
        let resp = client
            .get("https://www.googleapis.com/youtube/v3/playlists?part=snippet,contentDetails&mine=true&maxResults=50")
            .bearer_auth(access_token)
            .send()
            .await
            .map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("YouTube API devolvió HTTP {}", resp.status().as_u16()));
        }
        let body: Value = resp.json().await.map_err(|e| e.to_string())?;
        let items = body
            .get("items")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        let mut out = Vec::new();
        for item in items {
            let Some(id) = item.get("id").and_then(|v| v.as_str()) else {
                continue;
            };
            let title = item
                .get("snippet")
                .and_then(|s| s.get("title"))
                .and_then(|v| v.as_str())
                .unwrap_or("Playlist")
                .to_string();
            let count = item
                .get("contentDetails")
                .and_then(|c| c.get("itemCount"))
                .and_then(|v| v.as_u64())
                .unwrap_or(0) as usize;
            let thumb = item
                .get("snippet")
                .and_then(|s| s.get("thumbnails"))
                .and_then(|t| t.get("medium").or_else(|| t.get("default")))
                .and_then(|t| t.get("url"))
                .and_then(|v| v.as_str())
                .map(String::from);
            out.push(YouTubePlaylistSummary {
                id: id.to_string(),
                title,
                item_count: count,
                thumbnail: thumb,
            });
        }
        Ok(out)
    }
}
