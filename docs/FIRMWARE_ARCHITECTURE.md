# Firmware Architecture — MobileDabao (Updated Milestone 2B.2)

## 1. Workspace & Xous Application Layout

MobileDabao's firmware splits reusable `#![no_std]` logic in `firmware/` from the Xous target entry point in `C:\xous-core\apps-dabao\mobiledabao-agent\`:

| Component | Location | Purpose |
|---|---|---|
| `mobiledabao-proto` | `firmware/crates/mobiledabao-proto` | `#![no_std]` framed request/response codec (`MD` magic, v1 header, CRC-16/CCITT-FALSE) + bounded `FrameAccumulator` |
| `mobiledabao-hal` | `firmware/crates/mobiledabao-hal` | `#![no_std]` HAL traits (`UsbCdcTransport` with `flush()`, `GpioController`, `BioController`, `CryptoEngine`, `TrngSource`, `FirmwareLogger`) + Dabao pin safety constants (`PC13` reserved, `PB13`/`PB14` UART2) |
| `mobiledabao-cmd` | `firmware/crates/mobiledabao-cmd` | `#![no_std]` `FirmwareContext` command dispatcher (`process_request_frame`, `poll_once`) |
| `mobiledabao-agent-core` | `firmware/crates/mobiledabao-agent-core` | `#![no_std]` `BinarySerialBackend` trait, bounded `BinarySerialTransport` (3840B IPC chunk limit, 4096B RX staging), and `AgentRunner` (disconnect/reconnect accumulator reset) |
| `dabao-firmware` | `firmware/crates/dabao-firmware` | Unbound `#![no_std]` board skeleton (kept unbound for non-Xous checks) |
| `mobiledabao-agent` | `C:\xous-core\apps-dabao\mobiledabao-agent` | Xous `apps-dabao` detached app (`riscv32imac-unknown-xous-elf`) binding `usb-bao1x::UsbHid` (`SerialHookBinary` + `serial_send` + `status`) to `AgentRunner` |

---

## 2. Xous USB Binary Serial Integration (`mobiledabao-agent`)

1. **Non-Blocking Coordinator + Dedicated RX Reader Thread:**
   - `spawn_binary_rx_reader` opens a `UsbHid::new()` IPC connection and runs `usb_rx.serial_wait_binary()` (`Opcode::SerialHookBinary`, `SERIAL_BINARY_BUFLEN = 3840`) on a background thread, forwarding chunks through a bounded `std::sync::mpsc::sync_channel(8)`.
   - The main thread runs `AgentRunner::step()` on a `10 ms` idle poll via `ticktimer::Ticktimer`, checking `usb.status() == UsbDeviceState::Configured` so disconnects reset `FrameAccumulator` and RX staging without deadlocking.
2. **TX & Flush Safety:**
   - Responses are sent via `usb.serial_send()` (`Opcode::SerialSendDataBlocking`) in bounded chunks up to `3840` bytes with partial-write retry handling in `FirmwareContext::write_all_bounded()`.
   - `XousUsbBackend::flush_tx()` checks `is_usb_configured()` and intentionally avoids invoking `Opcode::SerialFlush` while `SerialHookBinary` is parked due to an upstream panic bug in `C:\xous-core\services\usb-bao1x\src\main.rs:751` (`buf.d.copy_from_slice` on an empty `Vec`).
3. **`ConsoleListener` Conflict Prevention:**
   - `mobiledabao-agent` **never** calls `serial_console_input_injection()`.
   - Built via `cargo xtask dabao mobiledabao-agent`, `apps.uf2` bundles only `mobiledabao-agent` alongside core `xous.uf2` services (`usb-bao1x` starts in `NoListener`), ensuring zero competition with `dabao-console`.

---

## 3. Capabilities Reported by `mobiledabao-agent`

- `usb_cdc_bound = true` (firmware USB binary serial adapter active; **physical Android OTG end-to-end test still pending**)
- `has_wifi_radio = false`, `has_ble_radio = false` (Dabao has no wireless radios)
- `usb_hid_supported = false`, `gpio_bound = false`, `bio_bound = false`, `crypto_hw_bound = false`, `trng_hw_bound = false` (deferred to Milestones 6–7)
