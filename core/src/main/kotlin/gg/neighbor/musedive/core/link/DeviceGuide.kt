// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.core.link

/** The Markdown `device.guide` answer: how Muse sees and operates this phone. */
object DeviceGuide {
    val text: String = """
        # Muse in Hand Android Controller

        This gadget is the **Muse in Hand** app running directly on the user's Android phone. It reads the screen through Android's accessibility service (texts, positions, and screenshots when asked) and operates allowed apps directly with taps, swipes, text entry and system actions. No extra hardware is involved.

        ## How to operate any app (Observe -> Act -> Verify)

        1. **Check status first:** Call `device.health` to confirm `device_name`, `device_model`, `ready`, `screen_on`, `locked`, `read_only`, `paused`, `blocked_app_in_front`, battery, storage, and foreground app.
        2. **Observe:** `phone.tap`, `phone.key`, `phone.swipe`, `phone.back`, `phone.open`, `phone.home`, `phone.type` and `phone.run` return the screen `texts` after waiting for the screen to settle, plus `settled`, `screen_changed`, `device_name` and `device_model`. For a fresh read use `phone.screen` with `include_image=false, upload=false`.
        3. **Zoom in when text is tiny:** Pass `crop: {x, y, w, h}` (in dp) to `phone.screen` to crop from the full-resolution screenshot before encoding. Out-of-bounds rectangles are clamped to the screen.
        4. **Open an app:** Call `phone.open` with the app name (or its package name) and inspect the returned texts.
        5. **Tap anything:**
           - Tap a `label` or a text's `x, y` (its centre) from the latest texts. Omit `wait_s` to wait until the screen settles (recommended).
           - For icons without text, look at the screenshot from `phone.screen` / `camera.capture` and call `phone.tap` with `(x, y)` in dp.
        6. **Type Japanese, English, or emoji:** Use `phone.type` with x,y or label (optional index) to tap the field first. Add enter=true to press Enter in the same call. `committed=true` means the field reads back the text. If Enter failed after `committed=true`, do not type the text again.

        ## Safety & Notes
        - Coordinates are dp (density-independent pixels) with origin `(0, 0)` at the top-left of the whole screen, status bar included (typically about `411 x 914`).
        - Text entries may carry `editable`, `focused`, `checked`, `selected`, `hint`, `password` (never read), `clickable` (true when the node or its container ancestor is clickable), and `scrollable`.
        - Every tool result includes `device_name` and `device_model` so multiple phones are never confused.
        - **Lock screen:** Muse in Hand never unlocks the phone. Locked commands fail with a reason.
        - **Wake screen:** Disabled by default per device. When enabled and the phone is unlocked, the screen wakes only for the duration of the command.
        - **Read-only mode:** Allows `device.health`, `device.guide`, `phone.screen`, and `camera.capture` only; all action tools are rejected.
        - **Owner confirmation:** Only high-risk actions (purchase/payment confirmation, data deletion, account/security changes) prompt by default and wait up to 90 seconds, auto-denying on timeout or denial. Normal typing, Enter, search, and regular taps run without prompting (Enter and protected-app confirmation are opt-in and off by default).
        - **Blocked apps:** Screen text and images are never returned while a blocked app is on screen.
    """.trimIndent()
}
