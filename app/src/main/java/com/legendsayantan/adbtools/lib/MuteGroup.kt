package com.legendsayantan.adbtools.lib

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import com.legendsayantan.adbtools.lib.Logger.Companion.log
import com.legendsayantan.adbtools.services.MuteGroupTile2Service
import com.legendsayantan.adbtools.services.MuteGroupTile3Service
import com.legendsayantan.adbtools.services.MuteGroupTileService
import org.json.JSONArray
import org.json.JSONObject

/**
 * Named sets of apps that are muted or unmuted together with one tap, from MixedAudio
 * or from a Quick Settings tile. One app can belong to several groups.
 *
 * Each group remembers whether it is muted. Unmuting a group leaves an app muted when
 * another group that holds it is still muted, so groups never undo each other.
 */
object MuteGroup {
    data class Group(val id: String, val name: String, val apps: Set<String>, val muted: Boolean)

    private const val PREFS = "mutegroup"
    private const val KEY_GROUPS = "groups"
    private const val KEY_OLD_APPS = "apps" // single group from v1.5.0
    private val PACKAGE_REGEX = Regex("^[A-Za-z0-9._]+$")
    const val TILE_COUNT = 3

    private val lock = Any()

    // ---- pure rules, unit tested ----

    /** Apps to change when muting or unmuting group [id]. */
    fun targetsFor(groups: List<Group>, id: String, mute: Boolean): Set<String> {
        val group = groups.firstOrNull { it.id == id } ?: return emptySet()
        return if (mute) group.apps else group.apps - heldByOthers(groups, id)
    }

    /** Apps of group [id] that other muted groups keep muted. */
    fun heldByOthers(groups: List<Group>, id: String): Set<String> =
        groups.filter { it.id != id && it.muted }.flatMap { it.apps }.toSet()

    /** For a muted group whose apps changed: which apps to mute and which to unmute. */
    fun editChanges(groups: List<Group>, before: Group, afterApps: Set<String>): Pair<Set<String>, Set<String>> {
        if (!before.muted) return emptySet<String>() to emptySet()
        val held = heldByOthers(groups, before.id)
        return (afterApps - before.apps) to ((before.apps - afterApps) - held)
    }

    fun getGroups(context: Context): List<Group> = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_GROUPS, null)
        if (raw == null) {
            // migrate the single group from v1.5.0 into the list
            val old = prefs.getStringSet(KEY_OLD_APPS, null)
            val groups = if (old.isNullOrEmpty()) emptyList()
            else listOf(Group(newId(), "Group 1", old.toSet(), false))
            save(context, groups)
            prefs.edit().remove(KEY_OLD_APPS).apply()
            return groups
        }
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val apps = o.getJSONArray("apps")
                Group(
                    o.getString("id"), o.getString("name"),
                    (0 until apps.length()).map { apps.getString(it) }.toSet(),
                    o.optBoolean("muted", false),
                )
            }
        } catch (e: Exception) {
            context.log(e.stackTraceToString())
            emptyList()
        }
    }

    fun getGroup(context: Context, id: String) = getGroups(context).firstOrNull { it.id == id }

    /** Creates a group, or replaces the one with the same id. Returns the saved group. */
    fun saveGroup(context: Context, id: String?, name: String, apps: Set<String>): Group = synchronized(lock) {
        val groups = getGroups(context).toMutableList()
        val clean = apps.filter { it.matches(PACKAGE_REGEX) }.toSet()
        val index = groups.indexOfFirst { it.id == id }
        val group = if (index >= 0) groups[index].copy(name = name.trim(), apps = clean)
        else Group(newId(), name.trim(), clean, false)
        if (index >= 0) groups[index] = group else groups.add(group)
        save(context, groups)
        group
    }

    /**
     * Saves a group, and when it is muted applies the change: added apps get muted,
     * removed apps get unmuted unless another muted group holds them.
     */
    fun saveAndApply(context: Context, id: String?, name: String, apps: Set<String>, callback: (String?) -> Unit) {
        val before = id?.let { getGroup(context, it) }
        val saved = saveGroup(context, id, name, apps)
        refreshTiles(context)
        if (before == null || !before.muted) {
            callback(null); return
        }
        val (toMute, toUnmute) = editChanges(getGroups(context), before, saved.apps)
        val cmds = toMute.map { "appops set $it PLAY_AUDIO deny" } + toUnmute.map { "appops set $it PLAY_AUDIO allow" }
        if (cmds.isEmpty()) {
            callback(null); return
        }
        ShizukuRunner.command(cmds.joinToString("; "), object : ShizukuRunner.CommandResultListener {
            override fun onCommandResult(output: String, done: Boolean) {
                if (done) callback(null)
            }

            override fun onCommandError(error: String) {
                context.log(error)
                callback(error)
            }
        })
    }

    /** Deletes a group. Apps it muted are unmuted unless another muted group holds them. */
    fun deleteGroup(context: Context, id: String, callback: (String?) -> Unit) {
        val group = getGroup(context, id) ?: run { callback(null); return }
        val finish = {
            synchronized(lock) { save(context, getGroups(context).filter { it.id != id }) }
            refreshTiles(context)
        }
        if (group.muted) {
            setMuted(context, id, false) { error ->
                if (error == null) finish()
                callback(error)
            }
        } else {
            finish(); callback(null)
        }
    }

    /**
     * Mutes (or unmutes) every app in the group with a single shell call.
     * Calls back with null on success, or an error message.
     */
    fun setMuted(context: Context, id: String, mute: Boolean, callback: (String?) -> Unit) {
        val groups = getGroups(context)
        val group = groups.firstOrNull { it.id == id } ?: run { callback("Group not found"); return }
        if (group.apps.isEmpty()) {
            callback("No apps in ${group.name} yet"); return
        }
        val targets = targetsFor(groups, id, mute)
        val markState = {
            synchronized(lock) {
                save(context, getGroups(context).map { if (it.id == id) it.copy(muted = mute) else it })
            }
            refreshTiles(context)
        }
        if (targets.isEmpty()) {
            // every app is still held muted by another group
            markState(); callback(null); return
        }
        val mode = if (mute) "deny" else "allow"
        val cmd = targets.joinToString("; ") { "appops set $it PLAY_AUDIO $mode" }
        ShizukuRunner.command(cmd, object : ShizukuRunner.CommandResultListener {
            override fun onCommandResult(output: String, done: Boolean) {
                if (done) {
                    markState(); callback(null)
                }
            }

            override fun onCommandError(error: String) {
                context.log(error)
                callback(error)
            }
        })
    }

    /** How many apps of the group stay muted after unmuting it, because other muted groups hold them. */
    fun heldByOtherGroups(context: Context, id: String): Set<String> {
        val groups = getGroups(context)
        val group = groups.firstOrNull { it.id == id } ?: return emptySet()
        return group.apps.intersect(heldByOthers(groups, id))
    }

    /** Asks the Quick Settings tiles to redraw with the current groups. */
    fun refreshTiles(context: Context) {
        listOf(
            MuteGroupTileService::class.java,
            MuteGroupTile2Service::class.java,
            MuteGroupTile3Service::class.java,
        ).forEach {
            try {
                TileService.requestListeningState(context, ComponentName(context, it))
            } catch (_: Exception) {
            }
        }
    }

    private fun save(context: Context, groups: List<Group>) {
        val arr = JSONArray()
        groups.forEach { g ->
            arr.put(
                JSONObject().put("id", g.id).put("name", g.name)
                    .put("apps", JSONArray(g.apps.toList())).put("muted", g.muted)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_GROUPS, arr.toString()).apply()
    }

    private fun newId() = System.currentTimeMillis().toString(36) + (0..999).random()
}
