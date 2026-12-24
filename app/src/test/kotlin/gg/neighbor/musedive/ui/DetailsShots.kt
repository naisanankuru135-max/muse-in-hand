// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import android.app.LocaleManager
import android.os.LocaleList
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = Shots.PHONE + "-ja")
class DetailsShots {
    @get:Rule val compose = createComposeRule()

    private val setup = SetupState(true, true, false, true, true)

    @Test fun settingsShowsGroupedSections() {
        compose.shoot("settings") { DetailsScreen(setup, {}, {}, {}) }
        compose.onNodeWithText("設定").assertIsDisplayed()
        compose.onNodeWithText("端末").assertIsDisplayed()
        compose.onNodeWithText("安全").assertIsDisplayed()
        compose.onNodeWithText("接続").assertIsDisplayed()
        compose.onNodeWithText("読ませないアプリ").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Shots.PHONE + "-ja-night")
    fun blockedAppsScreen() {
        compose.shoot("sub_blocked") { BlockedAppsScreen {} }
        compose.onNodeWithText("読ませないアプリ").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Shots.PHONE + "-ja-night")
    fun approvalSettingsScreen() {
        compose.shoot("sub_approval") { ApprovalSettingsScreen {} }
        compose.onNodeWithText("確認必須の操作").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Shots.PHONE + "-ja-night")
    fun auditLogScreen() {
        compose.shoot("sub_audit") { AuditLogScreen {} }
        compose.onNodeWithText("操作記録").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Shots.PHONE + "-ja-night")
    fun oppoCheckScreen() {
        compose.shoot("sub_oppo") { OppoCheckScreen(setup) {} }
        compose.onNodeWithText("常駐点検").assertIsDisplayed()
    }

    @Test fun japaneseDefaultLocale() {
        val app = RuntimeEnvironment.getApplication()
        val manager = app.getSystemService(LocaleManager::class.java)
        Language.wrap(app)
        assertEquals("ja", manager.applicationLocales.toLanguageTags())
        manager.applicationLocales = LocaleList.getEmptyLocaleList()
        Language.wrap(app)
        assertEquals("", manager.applicationLocales.toLanguageTags())
    }
}
