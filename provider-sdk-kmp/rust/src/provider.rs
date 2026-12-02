//! Author-facing types. Provider authors implement `MusicProvider` only.

use crate::models::Problem;
use crate::wire::WireError;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FailureCategory {
    Unsupported,
    NotFound,
    Authentication,
    Network,
    RateLimit,
    Timeout,
    InvalidResponse,
    Runtime,
}

impl FailureCategory {
    pub const fn as_str(self) -> &'static str {
        match self {
            FailureCategory::Unsupported => "Unsupported",
            FailureCategory::NotFound => "NotFound",
            FailureCategory::Authentication => "Authentication",
            FailureCategory::Network => "Network",
            FailureCategory::RateLimit => "RateLimit",
            FailureCategory::Timeout => "Timeout",
            FailureCategory::InvalidResponse => "InvalidResponse",
            FailureCategory::Runtime => "Runtime",
        }
    }
}

/// Business failure. Text must never contain credentials or private URLs.
#[derive(Debug, Clone, PartialEq)]
pub struct Failure {
    pub category: FailureCategory,
    pub message: String,
    /// Optional structured diagnostics emitted on wire envelope tag 2.
    pub problem: Option<Problem>,
}

impl Failure {
    pub fn new(category: FailureCategory, message: impl Into<String>) -> Self {
        Self { category, message: message.into(), problem: None }
    }

    /// Attach a structured [Problem]. The envelope becomes tag 2 when it carries
    /// at least one optional diagnostic field; a bare problem stays tag 1.
    pub fn with_problem(mut self, problem: Problem) -> Self {
        self.problem = Some(problem);
        self
    }

    /// The host replaces blank/oversized values with `InvalidResponse("Invalid provider failure")`.
    pub fn is_acceptable(&self) -> bool {
        !self.message.trim().is_empty()
            && self.message.chars().count() <= 4096
            && self.category.as_str().chars().count() <= 128
    }
}

impl std::fmt::Display for Failure {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}: {}", self.category.as_str(), self.message)
    }
}

impl std::error::Error for Failure {}

impl From<WireError> for Failure {
    fn from(error: WireError) -> Self {
        Failure::new(FailureCategory::Runtime, format!("Wire decoding error: {error}"))
    }
}

pub type ProviderResult<T> = Result<T, Failure>;

pub fn unsupported<T>() -> ProviderResult<T> {
    Err(Failure::new(FailureCategory::Unsupported, "Capability not supported"))
}

pub const FAILURE_REASON_LOGIN_REQUIRED: &str = "auth.login_required";
pub const FAILURE_REASON_SESSION_EXPIRED: &str = "auth.session_expired";
pub const FAILURE_REASON_CHALLENGE_REQUIRED: &str = "auth.challenge_required";
pub const FAILURE_REASON_ENTITLEMENT_REQUIRED: &str = "auth.entitlement_required";
pub const FAILURE_REASON_NOT_FOUND: &str = "resource.not_found";
pub const FAILURE_REASON_GEO_BLOCKED: &str = "resource.geo_blocked";
pub const FAILURE_REASON_COPYRIGHT_UNAVAILABLE: &str = "resource.copyright_unavailable";
pub const FAILURE_REASON_INVALID_SETTING: &str = "config.invalid_setting";
pub const FAILURE_REASON_RATE_LIMITED: &str = "upstream.rate_limited";
pub const FAILURE_REASON_HTTP_ERROR: &str = "upstream.http_error";
pub const FAILURE_REASON_PROTOCOL_CHANGED: &str = "upstream.protocol_changed";

pub const RECOVERY_RELOGIN: &str = "relogin";
pub const RECOVERY_OPEN_SETTINGS: &str = "open_settings";
pub const RECOVERY_SWITCH_QUALITY: &str = "switch_quality";
pub const RECOVERY_UPDATE_PROVIDER: &str = "update_provider";
pub const RECOVERY_RETRY_LATER: &str = "retry_later";
pub const RECOVERY_NONE: &str = "none";

pub fn fail_auth_required<T>(message: impl Into<String>) -> ProviderResult<T> {
    let message = message.into();
    Err(Failure::new(FailureCategory::Authentication, message.clone()).with_problem(Problem {
        category: FailureCategory::Authentication.as_str().to_string(),
        message,
        reason: Some(FAILURE_REASON_LOGIN_REQUIRED.to_string()),
        recovery_action: Some(RECOVERY_RELOGIN.to_string()),
        ..Problem::default()
    }))
}

pub fn fail_rate_limit<T>(message: impl Into<String>, retry_after_ms: Option<i64>) -> ProviderResult<T> {
    let message = message.into();
    Err(Failure::new(FailureCategory::RateLimit, message.clone()).with_problem(Problem {
        category: FailureCategory::RateLimit.as_str().to_string(),
        message,
        reason: Some(FAILURE_REASON_RATE_LIMITED.to_string()),
        retryable: Some(true),
        retry_after_ms: retry_after_ms.filter(|value| (0..=86_400_000).contains(value)),
        recovery_action: Some(RECOVERY_RETRY_LATER.to_string()),
        ..Problem::default()
    }))
}

pub fn fail_geo_blocked<T>(message: impl Into<String>) -> ProviderResult<T> {
    let message = message.into();
    Err(Failure::new(FailureCategory::NotFound, message.clone()).with_problem(Problem {
        category: FailureCategory::NotFound.as_str().to_string(),
        message,
        reason: Some(FAILURE_REASON_GEO_BLOCKED.to_string()),
        retryable: Some(false),
        ..Problem::default()
    }))
}

/// Cancellation for the invoke that is currently running. The host may call
/// cancel from another thread; poll this token between expensive steps.
#[derive(Clone, Default)]
pub struct CancelToken(Arc<AtomicBool>);

impl CancelToken {
    pub fn is_cancelled(&self) -> bool {
        self.0.load(Ordering::SeqCst)
    }

    pub fn reset(&self) {
        self.0.store(false, Ordering::SeqCst);
    }

    pub fn cancel(&self) {
        self.0.store(true, Ordering::SeqCst);
    }

    pub fn check(&self) -> ProviderResult<()> {
        if self.is_cancelled() {
            Err(Failure::new(FailureCategory::Timeout, "Operation cancelled"))
        } else {
            Ok(())
        }
    }
}

/// One immutable provider/account/credential/settings session.
///
/// `settings_json` is the raw JSON object the host passed to `create`; parse it
/// with the author's own JSON library. It is never re-serialized here.
#[derive(Clone)]
pub struct ProviderContext {
    pub provider_id: String,
    pub account_id: String,
    pub credential: Option<String>,
    pub settings_json: String,
    pub cancel: CancelToken,
}

impl ProviderContext {
    pub fn is_logged_in(&self) -> bool {
        self.credential.as_deref().is_some_and(|value| !value.trim().is_empty())
    }
}

impl std::fmt::Debug for ProviderContext {
    /// Credential is deliberately omitted so `{:?}` is safe to log.
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("ProviderContext")
            .field("provider_id", &self.provider_id)
            .field("account_id", &self.account_id)
            .field("credential", &self.credential.as_ref().map(|_| "<redacted>"))
            .finish()
    }
}

pub const MAX_CAPABILITIES: usize = 256;
