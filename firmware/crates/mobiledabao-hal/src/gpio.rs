use crate::HalError;

/// Verified Dabao port/pin designations from `baochip/dabao` pinout (`dabao_v3c`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PortBank {
    PortB,
    PortC,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PinId {
    pub bank: PortBank,
    pub index: u8,
}

/// PC13 is tied to PROG / USB SE0 disconnect logic and must never be used as general GPIO.
pub const RESERVED_PROG_USB_PIN: PinId = PinId {
    bank: PortBank::PortC,
    index: 13,
};

/// PB13/PB14 default to boot1 UART2 console (1,000,000 baud).
pub const UART2_RX_PIN: PinId = PinId {
    bank: PortBank::PortB,
    index: 13,
};
pub const UART2_TX_PIN: PinId = PinId {
    bank: PortBank::PortB,
    index: 14,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PullMode {
    None,
    PullUp,
    // Internal pull-downs are NOT supported by Baochip-1x hardware cells.
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PinDirection {
    Input,
    Output,
}

pub trait GpioController {
    fn configure(
        &mut self,
        pin: PinId,
        direction: PinDirection,
        pull: PullMode,
    ) -> Result<(), HalError>;
    fn read(&mut self, pin: PinId) -> Result<bool, HalError>;
    fn write(&mut self, pin: PinId, high: bool) -> Result<(), HalError>;
}

pub struct UnboundGpio;

impl GpioController for UnboundGpio {
    fn configure(
        &mut self,
        pin: PinId,
        _direction: PinDirection,
        _pull: PullMode,
    ) -> Result<(), HalError> {
        if pin == RESERVED_PROG_USB_PIN {
            return Err(HalError::ReservedPin(pin.index));
        }
        Err(HalError::DriverNotBound)
    }

    fn read(&mut self, pin: PinId) -> Result<bool, HalError> {
        if pin == RESERVED_PROG_USB_PIN {
            return Err(HalError::ReservedPin(pin.index));
        }
        Err(HalError::DriverNotBound)
    }

    fn write(&mut self, pin: PinId, _high: bool) -> Result<(), HalError> {
        if pin == RESERVED_PROG_USB_PIN {
            return Err(HalError::ReservedPin(pin.index));
        }
        Err(HalError::DriverNotBound)
    }
}
