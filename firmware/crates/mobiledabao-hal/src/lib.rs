#![no_std]

//! Hardware abstraction traits for MobileDabao firmware.
//!
//! IMPORTANT: This crate defines strictly honest interfaces and verified Dabao hardware
//! safety constraints. Unbound implementations return `Err(HalError::DriverNotBound)`
//! and never fabricate successful hardware operations.

pub mod bio;
pub mod crypto;
pub mod gpio;
pub mod logging;
pub mod usb;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HalError {
    DriverNotBound,
    NotImplemented,
    ReservedPin(u8),
    InvalidParameter,
    HardwareFault,
    WouldBlock,
}

/// Authoritative Dabao capability bitmap reported to the command processor.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct HardwareCapabilities {
    pub has_wifi_radio: bool,
    pub has_ble_radio: bool,
    pub usb_cdc_bound: bool,
    pub usb_hid_supported: bool,
    pub gpio_bound: bool,
    pub bio_bound: bool,
    pub crypto_hw_bound: bool,
    pub trng_hw_bound: bool,
}

impl HardwareCapabilities {
    /// Honest Milestone 1 baseline: Dabao has no radios, HID is unverified,
    /// and physical bao1x-hal drivers are not bound yet.
    pub const fn unbound_milestone1() -> Self {
        Self {
            has_wifi_radio: false,
            has_ble_radio: false,
            usb_cdc_bound: false,
            usb_hid_supported: false,
            gpio_bound: false,
            bio_bound: false,
            crypto_hw_bound: false,
            trng_hw_bound: false,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bio::{BioController, UnboundBio};
    use crate::gpio::{GpioController, PinDirection, PullMode, UnboundGpio, RESERVED_PROG_USB_PIN};

    #[test]
    fn reserved_pc13_pin_is_rejected() {
        let mut gpio = UnboundGpio;
        let err = gpio
            .configure(RESERVED_PROG_USB_PIN, PinDirection::Output, PullMode::None)
            .unwrap_err();
        assert_eq!(err, HalError::ReservedPin(13));
    }

    #[test]
    fn bio_rejects_out_of_range_core() {
        let mut bio = UnboundBio;
        assert_eq!(bio.start_core(4).unwrap_err(), HalError::InvalidParameter);
    }
}
