package com.legendsayantan.adbtools.lib

import android.content.Context
import com.legendsayantan.adbtools.lib.Logger.Companion.log

/**
 * A saved set of apps that can be muted or unmuted together with one tap,
 * from MixedAudio or from the Quick Settings tile.
 */
object MuteGroup {
    private const val PREFS = "mutegroup"
    private const val KEY_APPS = "apps"
    private val PACKAGE_REGEX = Regex("^[A-Za-z0-9._]+$")

    fun getApps(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_APPS, emptySet())?.toSet() ?: emptySet()

    fun setApps(context: Context, apps: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_APPS, apps.filter { it.matches(PACKAGE_REGEX) }.toSet()).apply()
    }

    /**
     * Reports whether every app in the group is currently muted.
     * Calls back with null when the group is empty or Shizuku fails.
     */
    fun queryMuted(context: Context, callback: (Boolean?) -> Unit) {
        val apps = getApps(context)
        if (apps.isEmpty()) {
            callback(null); return
        }
        ShizukuRunner.command("appops query-op PLAY_AUDIO deny",
            object : ShizukuRunner.CommandResultListener {
                override fun onCommandResult(output: String, done: Boolean) {
                    if (!done) return
                    val muted = output.lines().map { it.trim() }.toSet()
                    callback(apps.all { it in muted })
                }

                override fun onCommandError(error: String) {
                    context.log(error)
                    callback(null)
                }
            })
    }

    /**
     * Mutes (or unmutes) every app in the group with a single shell call.
     * Calls back with null on success, or an error message.
     */
    fun setMuted(context: Context, mute: Boolean, callback: (String?) -> Unit) {
        val apps = getApps(context)
        if (apps.isEmpty()) {
            callback("No apps in the mute group yet"); return
        }
        val mode = if (mute) "deny" else "allow"
        val cmd = apps.joinToString("; ") { "appops set $it PLAY_AUDIO $mode" }
        ShizukuRunner.command(cmd, object : ShizukuRunner.CommandResultListener {
            override fun onCommandResult(output: String, done: Boolean) {
                if (done) callback(null)
            }

            override fun onCommandError(error: String) {
                context.log(error)
                callback(error)
            }
        })
    }
}
