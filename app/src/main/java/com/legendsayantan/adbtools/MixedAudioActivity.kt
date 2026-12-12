package com.legendsayantan.adbtools

import android.content.pm.PackageManager
import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ImageView
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.legendsayantan.adbtools.adapters.AudioStateAdapter
import com.legendsayantan.adbtools.adapters.CheckableAppAdapter
import com.legendsayantan.adbtools.data.AudioState
import com.legendsayantan.adbtools.lib.Logger.Companion.log
import com.legendsayantan.adbtools.lib.MuteGroup
import com.legendsayantan.adbtools.lib.ShizukuRunner
import com.legendsayantan.adbtools.lib.Utils.Companion.initialiseStatusBar
import com.legendsayantan.adbtools.lib.Utils.Companion.loadApps
import com.legendsayantan.adbtools.services.SoundMasterService

/**
 * @author legendsayantan
 */
class MixedAudioActivity : AppCompatActivity() {
    val muteMap = HashMap<String, Boolean>()
    val focusMap = HashMap<String, AudioState>()
    lateinit var filterBtn : ImageView
    var filterBy = ""
    lateinit var recyclerView: RecyclerView
    lateinit var searchLayout: TextInputLayout
    lateinit var searchInput: TextInputEditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mixed_audio)
        initialiseStatusBar()
        Toast.makeText(applicationContext, "Loading apps...", Toast.LENGTH_SHORT).show()
        Thread {
            reloadApps()
        }.start()
        MaterialAlertDialogBuilder(this).apply {
            setTitle("Warning!")
            setMessage(
                if (SoundMasterService.running) getString(R.string.do_not_un_mute_apps_that_are_being_controlled_by_soundmaster)
                else getString(R.string.force_applying_mixedaudio_may_crash)
            )
            setPositiveButton("understood") { _, _ -> }
            create().show()
        }
        filterBtn = findViewById(R.id.imageSearch)
        filterBtn.setOnClickListener { toggleSearch() }
        recyclerView = findViewById(R.id.apps)
        searchLayout = findViewById(R.id.searchLayout)
        searchInput = findViewById(R.id.searchInput)
        searchInput.doAfterTextChanged {
            filterBy = it?.toString()?.trim() ?: ""
            applyFilter()
        }
        findViewById<ImageView>(R.id.imageRestore).setOnClickListener { restoreAll() }
        findViewById<ImageView>(R.id.imageMuteGroup).setOnClickListener { showMuteGroupDialog() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun appLabel(pkg: String) = focusMap[pkg]?.name ?: getAppName(pkg)

    /** Lists every mute group with its own mute/unmute, edit and delete buttons. */
    private fun showMuteGroupDialog() {
        val groups = MuteGroup.getGroups(this)
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
        }
        list.addView(TextView(this).apply {
            text = getString(R.string.mute_group_desc)
            setPadding(0, 0, 0, dp(12))
        })
        if (groups.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No groups yet."
                setPadding(0, 0, 0, dp(8))
            })
        }
        groups.forEachIndexed { index, g ->
            val card = com.google.android.material.card.MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(6))
            }
            body.addView(TextView(this).apply {
                text = g.name + if (index < MuteGroup.TILE_COUNT) "  ·  tile ${index + 1}" else ""
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            body.addView(TextView(this).apply {
                val state = if (g.muted) "Muted" else "Playing"
                val names = g.apps.map { appLabel(it) }.sorted()
                text = "$state  ·  ${g.apps.size} app(s)" +
                        if (names.isEmpty()) "" else "\n" + names.joinToString(", ")
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.addView(MaterialButton(this).apply {
                text = if (g.muted) "Unmute" else "Mute"
                setOnClickListener {
                    dialog.dismiss()
                    toggleGroup(g)
                }
            })
            buttons.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Edit"
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
                setOnClickListener {
                    dialog.dismiss()
                    editMuteGroup(g)
                }
            })
            buttons.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = "Delete"
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(4) }
                setOnClickListener {
                    dialog.dismiss()
                    confirmDeleteGroup(g)
                }
            })
            body.addView(buttons)
            card.addView(body)
            list.addView(card)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(list) }
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.mute_groups))
            .setView(scroll)
            .setPositiveButton(getString(R.string.mute_group_new)) { _, _ -> editMuteGroup(null) }
            .setNegativeButton("Close") { _, _ -> }
            .create()
        dialog.show()
    }

    private fun toggleGroup(g: MuteGroup.Group) {
        val mute = !g.muted
        val held = if (mute) emptySet() else MuteGroup.heldByOtherGroups(this, g.id)
        MuteGroup.setMuted(this, g.id, mute) { error ->
            runOnUiThread {
                val msg = error ?: when {
                    mute -> "${g.name} muted"
                    held.isEmpty() -> "${g.name} unmuted"
                    else -> "${g.name} unmuted. Still muted by another group: " +
                            held.joinToString(", ") { appLabel(it) }
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                showMuteGroupDialog()
            }
            if (error == null) reloadApps()
        }
    }

    private fun confirmDeleteGroup(g: MuteGroup.Group) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete ${g.name}?")
            .setMessage(
                if (g.muted) "Its apps will be unmuted, except those still muted by another group."
                else "The apps themselves are not changed."
            )
            .setPositiveButton("Delete") { _, _ ->
                MuteGroup.deleteGroup(this, g.id) { error ->
                    runOnUiThread {
                        Toast.makeText(this, error ?: "${g.name} deleted", Toast.LENGTH_SHORT).show()
                        showMuteGroupDialog()
                    }
                    if (error == null) reloadApps()
                }
            }
            .setNegativeButton("Cancel") { _, _ -> showMuteGroupDialog() }
            .show()
    }

    /** Creates a group when [existing] is null, otherwise edits its name and apps. */
    private fun editMuteGroup(existing: MuteGroup.Group?) {
        if (focusMap.isEmpty()) {
            Toast.makeText(this, "Apps are still loading, try again in a moment", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = (existing?.apps ?: emptySet()).toMutableSet()
        // chosen apps first, then alphabetical
        val apps = HashMap(focusMap).entries
            .sortedWith(compareBy({ it.key !in selected }, { it.value.name.lowercase() }))
            .map { it.key to it.value.name }
        val view = layoutInflater.inflate(R.layout.dialog_app_picker, null)
        val list = view.findViewById<RecyclerView>(R.id.pickerList)
        val empty = view.findViewById<TextView>(R.id.pickerEmpty)
        val search = view.findViewById<TextInputEditText>(R.id.pickerSearch)
        val nameField = view.findViewById<TextInputEditText>(R.id.pickerName)
        val groupCount = MuteGroup.getGroups(this).size
        nameField.setText(existing?.name ?: "Group ${groupCount + 1}")
        val heading = if (existing == null) getString(R.string.mute_group_new) else "Edit ${existing.name}"
        val title = { "$heading (${selected.size} selected)" }
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        val adapter = CheckableAppAdapter(apps, selected) { dialog.setTitle(title()) }
        list.adapter = adapter
        search.doAfterTextChanged {
            adapter.filter(it?.toString() ?: "")
            empty.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
        }
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title())
            .setView(view)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel") { _, _ -> showMuteGroupDialog() }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameField.text?.toString()?.trim().orEmpty()
                val clash = MuteGroup.getGroups(this).any { it.id != existing?.id && it.name.equals(name, true) }
                when {
                    name.isEmpty() -> nameField.error = "Give the group a name"
                    clash -> nameField.error = "Another group already has this name"
                    selected.isEmpty() -> Toast.makeText(this, "Pick at least one app", Toast.LENGTH_SHORT).show()
                    else -> {
                        dialog.dismiss()
                        MuteGroup.saveAndApply(this, existing?.id, name, selected.toSet()) { error ->
                            runOnUiThread {
                                Toast.makeText(
                                    this, error ?: "$name saved with ${selected.size} app(s)", Toast.LENGTH_SHORT
                                ).show()
                                showMuteGroupDialog()
                            }
                            if (error == null && existing?.muted == true) reloadApps()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun reloadApps() {
        //read muted status
        muteMap.clear()
        focusMap.clear()
        ShizukuRunner.command("appops query-op PLAY_AUDIO deny",
            object : ShizukuRunner.CommandResultListener {
                override fun onCommandResult(
                    output: String,
                    done: Boolean
                ) {
                    if (done) {
                        output.split("\n").forEach { muteMap.putIfAbsent(it, true) }
                        ShizukuRunner.command("appops query-op PLAY_AUDIO allow",
                            object : ShizukuRunner.CommandResultListener {
                                override fun onCommandResult(
                                    output: String,
                                    done: Boolean
                                ) {
                                    if (done) {
                                        output.split("\n")
                                            .forEach { muteMap.putIfAbsent(it, false) }
                                    }

                                    //read focus status
                                    ShizukuRunner.command("appops query-op TAKE_AUDIO_FOCUS ignore ",
                                        object : ShizukuRunner.CommandResultListener {
                                            override fun onCommandResult(
                                                output: String,
                                                done: Boolean
                                            ) {
                                                if (done) {
                                                    output.split("\n").forEach {
                                                        if (it.isNotBlank())
                                                            focusMap.putIfAbsent(
                                                                it,
                                                                AudioState(
                                                                    getAppName(it),
                                                                    muteMap[it] ?: false,
                                                                    AudioState.Focus.IGNORED
                                                                )
                                                            )
                                                    }
                                                    ShizukuRunner.command("appops query-op TAKE_AUDIO_FOCUS deny ",
                                                        object :
                                                            ShizukuRunner.CommandResultListener {
                                                            override fun onCommandResult(
                                                                output: String,
                                                                done: Boolean
                                                            ) {
                                                                if (done) {
                                                                    output.split("\n").forEach {
                                                                        if (it.isNotBlank())
                                                                            focusMap.putIfAbsent(
                                                                                it,
                                                                                AudioState(
                                                                                    getAppName(it),
                                                                                    muteMap[it]
                                                                                        ?: false,
                                                                                    AudioState.Focus.DENIED
                                                                                )
                                                                            )
                                                                    }
                                                                    ShizukuRunner.command("appops query-op TAKE_AUDIO_FOCUS allow ",
                                                                        object :
                                                                            ShizukuRunner.CommandResultListener {
                                                                            override fun onCommandResult(
                                                                                output: String,
                                                                                done: Boolean
                                                                            ) {
                                                                                if (done) {
                                                                                    output.split("\n")
                                                                                        .forEach {
                                                                                            if (it.isNotBlank())
                                                                                                focusMap.putIfAbsent(
                                                                                                    it,
                                                                                                    AudioState(
                                                                                                        getAppName(
                                                                                                            it
                                                                                                        ),
                                                                                                        muteMap[it]
                                                                                                            ?: false,
                                                                                                        AudioState.Focus.ALLOWED
                                                                                                    )
                                                                                                )
                                                                                        }

                                                                                    loadApps (callback = {
                                                                                        runOnUiThread {
                                                                                            Toast.makeText(applicationContext, "${it.size} apps found", Toast.LENGTH_LONG).show()
                                                                                        }
                                                                                        it.forEach { pkg ->
                                                                                            focusMap.putIfAbsent(
                                                                                                pkg,
                                                                                                AudioState(
                                                                                                    getAppName(
                                                                                                        pkg
                                                                                                    ),
                                                                                                    muteMap[pkg]
                                                                                                        ?: false,
                                                                                                    AudioState.Focus.ALLOWED
                                                                                                )
                                                                                            )
                                                                                        }

                                                                                        focusMap.remove("")
                                                                                        //update UI
                                                                                        runOnUiThread { applyFilter() }
                                                                                    }, errorCallback = {
                                                                                        onShizukuError(it)
                                                                                    })
                                                                                }
                                                                            }
                                                                            override fun onCommandError(error: String) {
                                                                                onShizukuError(error)
                                                                            }
                                                                        })
                                                                }
                                                            }
                                                            override fun onCommandError(error: String) {
                                                                onShizukuError(error)
                                                            }
                                                        })
                                                }
                                            }
                                            override fun onCommandError(error: String) {
                                                onShizukuError(error)
                                            }
                                        })
                                }
                                override fun onCommandError(error: String) {
                                    onShizukuError(error)
                                }
                            })
                    }
                }

                override fun onCommandError(error: String) {
                    onShizukuError(error)
                }
            })
    }

    private fun getAppName(pkg: String): String {
        try {
            val appInfo = packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
            return appInfo.loadLabel(packageManager).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            e.printStackTrace()
            log(e.stackTraceToString())
        }
        return pkg
    }

    /** Shows the list, narrowed to apps whose name or package contains the search text. */
    private fun applyFilter() {
        val snapshot = HashMap(focusMap)
        val data = if (filterBy.isBlank()) snapshot
        else HashMap(snapshot.filter {
            it.key.contains(filterBy, true) || it.value.name.contains(filterBy, true)
        })
        recyclerView.adapter = AudioStateAdapter(this, data) { pkg, state ->
            showChangeDialog(pkg, state)
        }
    }

    private fun toggleSearch() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (searchLayout.visibility == View.VISIBLE) {
            searchInput.setText("")
            searchLayout.visibility = View.GONE
            imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
            filterBtn.setImageResource(R.drawable.baseline_filter_list_24)
        } else {
            searchLayout.visibility = View.VISIBLE
            searchInput.requestFocus()
            imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
            filterBtn.setImageResource(R.drawable.baseline_filter_list_off_24)
        }
    }

    private fun restoreAll(){
        val dialog = MaterialAlertDialogBuilder(this).apply {
            setPositiveButton("Cancel") { _, _ -> }
        }.create()
        dialog.setTitle("Restore settings")
        dialog.setMessage("Select operation for all apps:")
        val layout = LinearLayout(this)
        layout.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        layout.setPadding(50, 0, 50, 0)
        layout.orientation = LinearLayout.VERTICAL
        layout.addView(MaterialButton(this).apply {
            text = context.getString(R.string.unmute_all_apps)
            setOnClickListener {
                focusMap.filter { it.value.muted }.forEach { (t, u) ->
                    runCommand("appops set $t PLAY_AUDIO allow",false)
                }
                dialog.dismiss()
                reloadApps()
            }
        })
        layout.addView(MaterialButton(this).apply {
            text = context.getString(R.string.disable_all_mixedaudio)
            setOnClickListener {
                focusMap.filter { it.value.focus != AudioState.Focus.ALLOWED }.forEach { (t, u) ->
                    runCommand("appops set $t TAKE_AUDIO_FOCUS allow",false)
                }
                dialog.dismiss()
                reloadApps()
            }
        })
        dialog.setView(layout)
        dialog.show()
    }

    private fun showChangeDialog(packageName: String, state: AudioState) {
        val dialog = MaterialAlertDialogBuilder(this).apply {
            setPositiveButton("Cancel") { _, _ -> }
        }.create()
        dialog.setTitle(getString(R.string.mixedaudio))
        dialog.setMessage("Select operation for ${state.name} :")
        val layout = LinearLayout(this)
        layout.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        layout.setPadding(50, 0, 50, 0)
        layout.orientation = LinearLayout.VERTICAL
        val btns = linkedMapOf(
            "Mute app audio" to "appops set $packageName PLAY_AUDIO deny",
            "Unmute app audio" to "appops set $packageName PLAY_AUDIO allow",
            "Disable MixedAudio" to "appops set $packageName TAKE_AUDIO_FOCUS allow",
            "Enable MixedAudio" to "appops set $packageName TAKE_AUDIO_FOCUS ignore",
            "Force Enable MixedAudio" to "appops set $packageName TAKE_AUDIO_FOCUS deny"
        )
        btns.remove(btns.keys.toList()[if (state.muted) 0 else 1])
        btns.remove(btns.keys.toList()[state.focus.ordinal + 1])

        btns.forEach { (t, u) ->
            layout.addView(MaterialButton(this).apply {
                text = t
                setOnClickListener {
                    runCommand(u)
                    dialog.dismiss()
                }
            })
        }
        dialog.setView(layout)
        dialog.show()
    }
    private fun runCommand(cmd:String,reload:Boolean=true){
        ShizukuRunner.command(cmd, object : ShizukuRunner.CommandResultListener {
            override fun onCommandResult(output: String, done: Boolean) {
                if (done) {
                    runOnUiThread {
                        Toast.makeText(this@MixedAudioActivity,
                            output.ifBlank { "Success" }, Toast.LENGTH_SHORT
                        ).show()
                    }
                    if(reload)reloadApps()
                }
            }

            override fun onCommandError(error: String) {
                onShizukuError(error)
            }
        })
    }
    private fun onShizukuError(err:String){
        applicationContext.log(err)
        runOnUiThread {
            Toast.makeText(this@MixedAudioActivity,
                "Error loading apps : $err", Toast.LENGTH_LONG
            ).show()
        }
    }
}