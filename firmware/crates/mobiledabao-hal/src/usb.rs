use crate::HalError;

/// USB CDC-ACM transport abstraction (Milestone 2B.2+ will bind to xous `usb-bao1x`).
pub trait UsbCdcTransport {
    fn is_configured(&self) -> bool;
    fn read_packet(&mut self, buf: &mut [u8]) -> Result<usize, HalError>;
    fn write_packet(&mut self, data: &[u8]) -> Result<usize, HalError>;
    fn flush(&mut self) -> Result<(), HalError>;
}

pub struct UnboundUsbCdc;

impl UsbCdcTransport for UnboundUsbCdc {
    fn is_configured(&self) -> bool {
        false
    }

    fn read_packet(&mut self, _buf: &mut [u8]) -> Result<usize, HalError> {
        Err(HalError::DriverNotBound)
    }

    fn write_packet(&mut self, _data: &[u8]) -> Result<usize, HalError> {
        Err(HalError::DriverNotBound)
    }

    fn flush(&mut self) -> Result<(), HalError> {
        Err(HalError::DriverNotBound)
    }
}
