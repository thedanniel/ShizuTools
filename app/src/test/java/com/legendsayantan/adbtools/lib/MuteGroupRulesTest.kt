package com.legendsayantan.adbtools.lib

import com.legendsayantan.adbtools.lib.MuteGroup.Group
import org.junit.Assert.assertEquals
import org.junit.Test

class MuteGroupRulesTest {
    private val youtube = "com.google.android.youtube"
    private val spotify = "com.spotify.music"
    private val tiktok = "com.zhiliaoapp.musically"
    private val insta = "com.instagram.android"

    private fun group(id: String, muted: Boolean, vararg apps: String) = Group(id, id, apps.toSet(), muted)

    @Test
    fun mutingTargetsEveryAppInTheGroup() {
        val groups = listOf(group("night", false, youtube, spotify), group("work", false, tiktok))
        assertEquals(setOf(youtube, spotify), MuteGroup.targetsFor(groups, "night", true))
    }

    @Test
    fun unmutingLeavesAppsHeldByAnotherMutedGroup() {
        // YouTube is in both groups; "work" is still muted, so YouTube must stay muted
        val groups = listOf(group("night", true, youtube, spotify), group("work", true, youtube, tiktok))
        assertEquals(setOf(spotify), MuteGroup.targetsFor(groups, "night", false))
    }

    @Test
    fun unmutingFreesSharedAppWhenOtherGroupIsNotMuted() {
        val groups = listOf(group("night", true, youtube, spotify), group("work", false, youtube, tiktok))
        assertEquals(setOf(youtube, spotify), MuteGroup.targetsFor(groups, "night", false))
    }

    @Test
    fun unmutingWhenEveryAppIsHeldChangesNothing() {
        val groups = listOf(group("night", true, youtube), group("work", true, youtube, tiktok))
        assertEquals(emptySet<String>(), MuteGroup.targetsFor(groups, "night", false))
    }

    @Test
    fun unknownGroupTargetsNothing() {
        assertEquals(emptySet<String>(), MuteGroup.targetsFor(emptyList(), "x", true))
    }

    @Test
    fun editingUnmutedGroupChangesNoApps() {
        val night = group("night", false, youtube)
        val (mute, unmute) = MuteGroup.editChanges(listOf(night), night, setOf(spotify))
        assertEquals(emptySet<String>(), mute)
        assertEquals(emptySet<String>(), unmute)
    }

    @Test
    fun editingMutedGroupMutesAddedAndUnmutesRemoved() {
        val night = group("night", true, youtube, spotify)
        val work = group("work", true, insta)
        val (mute, unmute) = MuteGroup.editChanges(listOf(night, work), night, setOf(spotify, tiktok))
        assertEquals(setOf(tiktok), mute)
        assertEquals(setOf(youtube), unmute)
    }

    @Test
    fun removedAppStaysMutedWhenAnotherMutedGroupHoldsIt() {
        val night = group("night", true, youtube, spotify)
        val work = group("work", true, youtube)
        val (_, unmute) = MuteGroup.editChanges(listOf(night, work), night, setOf(spotify))
        assertEquals(emptySet<String>(), unmute)
    }
}
