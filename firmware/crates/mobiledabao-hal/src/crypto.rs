use crate::HalError;

/// Hardware cryptographic & TRNG abstraction (AES/SHA/PKE/TRNG in Milestone 7).
pub trait CryptoEngine {
    fn is_hardware_backed(&self) -> bool;
    fn sha256(&mut self, input: &[u8], out_digest: &mut [u8; 32]) -> Result<(), HalError>;
}

pub trait TrngSource {
    fn is_hardware_backed(&self) -> bool;
    fn fill_random(&mut self, out: &mut [u8]) -> Result<(), HalError>;
}

pub struct UnboundCrypto;

impl CryptoEngine for UnboundCrypto {
    fn is_hardware_backed(&self) -> bool {
        false
    }

    fn sha256(&mut self, _input: &[u8], _out_digest: &mut [u8; 32]) -> Result<(), HalError> {
        Err(HalError::DriverNotBound)
    }
}

pub struct UnboundTrng;

impl TrngSource for UnboundTrng {
    fn is_hardware_backed(&self) -> bool {
        false
    }

    fn fill_random(&mut self, _out: &mut [u8]) -> Result<(), HalError> {
        Err(HalError::DriverNotBound)
    }
}
