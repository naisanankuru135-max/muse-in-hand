// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList

object Language {
    private fun prefs(context: Context) = context.getSharedPreferences("language", Context.MODE_PRIVATE)

    fun wrap(context: Context): Context {
        val prefs = prefs(context)
        val tag = prefs.getString("choice", "ja") ?: "ja"
        if (Build.VERSION.SDK_INT >= 33) {
            if (!prefs.getBoolean("initialized", false)) {
                val manager = context.getSystemService(LocaleManager::class.java)
                if (manager.applicationLocales.isEmpty) manager.applicationLocales = LocaleList.forLanguageTags(tag)
                prefs.edit().putBoolean("initialized", true).apply()
            }
            return context
        }
        return context.createConfigurationContext(Configuration().apply { setLocales(LocaleList.forLanguageTags(tag)) })
    }

    fun choose(context: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            prefs(context).edit().putString("choice", tag).apply()
        }
    }
}
