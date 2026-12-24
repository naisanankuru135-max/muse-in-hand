// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.link

import android.app.Activity
import android.os.Bundle

/**
 * Translucent recovery trampoline launched when Android 12+ blocks starting [MuseLinkService]
 * directly from the background accessibility service. Starts the link service and closes immediately.
 */
class LinkReviveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MuseLinkService.start(this)
        finish()
    }
}
