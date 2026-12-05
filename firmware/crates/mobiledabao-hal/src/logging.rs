#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FwLogLevel {
    Debug,
    Info,
    Warn,
    Error,
}

pub trait FirmwareLogger {
    fn log(&mut self, level: FwLogLevel, tag: &str, message: &str);
}

pub struct NoopLogger;

impl FirmwareLogger for NoopLogger {
    fn log(&mut self, _level: FwLogLevel, _tag: &str, _message: &str) {}
}
