use crate::HalError;

/// Baochip-1x BIO co-processor cluster specification: 4x 700 MHz PicoRV32 cores (4 KiB RAM each).
pub const BIO_CORE_COUNT: u8 = 4;

pub trait BioController {
    fn core_count(&self) -> u8 {
        BIO_CORE_COUNT
    }
    fn load_program(&mut self, core_index: u8, machine_code: &[u32]) -> Result<(), HalError>;
    fn start_core(&mut self, core_index: u8) -> Result<(), HalError>;
    fn stop_core(&mut self, core_index: u8) -> Result<(), HalError>;
}

pub struct UnboundBio;

impl BioController for UnboundBio {
    fn load_program(&mut self, core_index: u8, _machine_code: &[u32]) -> Result<(), HalError> {
        if core_index >= BIO_CORE_COUNT {
            return Err(HalError::InvalidParameter);
        }
        Err(HalError::DriverNotBound)
    }

    fn start_core(&mut self, core_index: u8) -> Result<(), HalError> {
        if core_index >= BIO_CORE_COUNT {
            return Err(HalError::InvalidParameter);
        }
        Err(HalError::DriverNotBound)
    }

    fn stop_core(&mut self, core_index: u8) -> Result<(), HalError> {
        if core_index >= BIO_CORE_COUNT {
            return Err(HalError::InvalidParameter);
        }
        Err(HalError::DriverNotBound)
    }
}
