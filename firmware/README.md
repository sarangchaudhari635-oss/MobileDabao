# MobileDabao Firmware Workspace

## Crate Separation

1. `crates/mobiledabao-proto` (`#![no_std]`): Framed request/response wire protocol codec + CRC-16/CCITT.
2. `crates/mobiledabao-hal` (`#![no_std]`): Pure hardware abstraction traits for USB CDC, GPIO, BIO, Crypto, TRNG, and Logging with Dabao pin safety constants (`PC13` reserved, `PB13`/`PB14` UART2 console, 3.3V-only, no internal pull-downs).
3. `crates/mobiledabao-cmd` (`#![no_std]`): Command dispatcher & application logic isolated from hardware drivers.
4. `crates/dabao-firmware` (`#![no_std]`): Dabao board integration crate. Currently unbound until `betrusted-io/xous-core` (`bao1x-hal` / `utralib` / `bao1x-boot`) is cloned and inspected in Milestone 2.

## Verification Commands

```powershell
cargo test --workspace
cargo check --workspace --target riscv32imac-unknown-none-elf
```
