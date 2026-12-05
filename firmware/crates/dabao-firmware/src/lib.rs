#![no_std]

//! Baochip-1x Dabao target firmware integration crate.
//!
//! Milestone 1 Status:
//! - Target ISA verified locally: `riscv32imac-unknown-none-elf`.
//! - Upstream `betrusted-io/xous-core` (`bao1x-hal`, `utralib`, `bao1x-boot`, and
//!   `riscv32imac-unknown-xous-elf`) is not yet cloned locally.
//! - Consequently, no memory map, linker script, or Corigine USB UDC registers are
//!   invented here. Milestone 2 will clone/inspect `xous-core` and bind concrete
//!   Dabao USB CDC-ACM, GPIO, BIO, Crypto, and TRNG drivers to `mobiledabao-hal`.

use mobiledabao_cmd::{FirmwareContext, FirmwareIdentity};
use mobiledabao_hal::bio::UnboundBio;
use mobiledabao_hal::crypto::{UnboundCrypto, UnboundTrng};
use mobiledabao_hal::gpio::UnboundGpio;
use mobiledabao_hal::logging::NoopLogger;
use mobiledabao_hal::usb::UnboundUsbCdc;
use mobiledabao_hal::HardwareCapabilities;

pub type UnboundDabaoContext = FirmwareContext<
    UnboundUsbCdc,
    UnboundGpio,
    UnboundBio,
    UnboundCrypto,
    UnboundTrng,
    NoopLogger,
>;

pub fn create_unbound_context() -> UnboundDabaoContext {
    FirmwareContext {
        identity: FirmwareIdentity {
            board: "baochip-1x-dabao",
            firmware_version: env!("CARGO_PKG_VERSION"),
            execution_mode: "milestone1-unbound",
        },
        capabilities: HardwareCapabilities::unbound_milestone1(),
        usb: UnboundUsbCdc,
        gpio: UnboundGpio,
        bio: UnboundBio,
        crypto: UnboundCrypto,
        trng: UnboundTrng,
        logger: NoopLogger,
    }
}
