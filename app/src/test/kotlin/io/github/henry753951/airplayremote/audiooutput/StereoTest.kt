package io.github.henry753951.airplayremote.audiooutput

import io.github.henry753951.airplayremote.audiooutput.protocol.AirplayDevice
import io.github.henry753951.airplayremote.audiooutput.protocol.splitStereo
import org.junit.Assert.*
import org.junit.Test

class StereoTest {
    private fun speaker(
        name: String, id: Int, leader: Boolean = false, group: String = "a+1+b",
        model: String = "AudioAccessory5,1", deviceId: String = "aa:bb:cc:dd:ee:0$id", label: String = "小耳朵",
        pairId: String = ""
    ) =
        SpeakerRecord(AirplayDevice(name, "192.168.1.$id", 7000), mapOf(
            "gid" to group, "gpn" to label, "model" to model, "deviceid" to deviceId,
            "tsid" to pairId, "igl" to if (leader) "1" else "0"
        ).mapValues { it.value.encodeToByteArray() })

    @Test fun defaultChannelsUseGroupLeaderRegardlessOfAliasAndDiscoveryOrder() {
        val l = speaker("左耳", 2)
        val r = speaker("右耳", 3, true)
        val choices = speakerChoices(listOf(l, r, l))
        assertEquals(listOf("小耳朵 (L+R)", "左耳", "右耳"), choices.map { it.name })
        assertEquals(r.device.host, choices.first().output(null).host)
        assertEquals(l.device, choices.first().output(null).right)
        assertEquals(l.device, speakerChoices(listOf(l)).single().output(null))
    }

    @Test fun savedLeftFollowsPhysicalDeviceAfterRenameAndRediscovery() {
        val leader = speaker("玄关", 2, leader = true)
        val follower = speaker("客厅", 3)
        val pair = speakerChoices(listOf(leader, follower)).first()
        val savedLeft = requireNotNull(pair.channels(null)).second.identity
        assertEquals(follower.device.host, pair.output(savedLeft).host)
        assertEquals(leader.device, pair.output(savedLeft).right)

        val renamedFollower = speaker("书架", 4, deviceId = follower.identity.uppercase())
        val renamedLeader = speaker("茶几", 5, leader = true, deviceId = leader.identity)
        val rediscovered = speakerChoices(listOf(renamedFollower, renamedLeader)).first()
        assertEquals(pair.stereoGroup, rediscovered.stereoGroup)
        assertEquals(renamedFollower.device.host, rediscovered.output(savedLeft).host)
        assertEquals(renamedLeader.device, rediscovered.output(savedLeft).right)

        val newLeader = speaker("书架", 4, leader = true, deviceId = follower.identity)
        val newFollower = speaker("茶几", 5, deviceId = leader.identity)
        val regrouped = speakerChoices(listOf(newFollower, newLeader)).first()
        assertEquals(newLeader.device.host, regrouped.output(savedLeft).host)
        assertEquals(newFollower.device, regrouped.output(savedLeft).right)
    }

    @Test fun excludesAmbiguousAndUnrelatedDevices() {
        val l = speaker("左耳", 2, true)
        val r = speaker("右耳", 3)
        assertEquals(listOf("左耳", "Mac"), speakerChoices(listOf(l, speaker("Mac", 3, model = "MacBookPro"))).map { it.name })
        for (others in listOf(listOf(r, speaker("Third", 4)), listOf(speaker("Mac", 3, model = "MacBook")),
            listOf(speaker("Elsewhere", 4, group = "other")), listOf(speaker("Leader", 5, true)))) {
            assertTrue(speakerChoices(others + l).none { it.stereoGroup != null })
        }
    }

    private val base = "12345678-1234-5678-9012-123456789abc"
    private val session = "$base+1+00000000-0000-0000-0000-000000000001"

    @Test fun keepsPairAndChannelPreferenceWhenBothMembersAdvertiseLeadership() {
        val original = speakerChoices(listOf(speaker("A", 2, true, session), speaker("B", 3, false, session))).first()
        val active = speaker("A", 2, true, session.dropLast(1) + "2")
        val idle = speaker("B", 3, true, "${base.uppercase()}+0")
        for (records in listOf(listOf(idle, active), listOf(active, idle))) {
            val choices = speakerChoices(records)
            assertEquals(3, choices.size)
            val pair = choices.first()
            assertEquals("小耳朵 (L+R)", pair.name)
            assertEquals(groupKey(session), original.stereoGroup)
            assertEquals(original.stereoGroup, pair.stereoGroup)
            assertEquals(idle.device, pair.output(null).right)
            assertEquals(active.device, pair.output(idle.identity).right)
        }
    }

    @Test fun sharedStereoIdSurvivesSessionChangeWithoutALeader() {
        val a = speaker("A", 2, group = "new-session", pairId = base)
        val b = speaker("B", 3, group = "new-session", pairId = base.uppercase())
        val pair = speakerChoices(listOf(b, a)).first()
        assertEquals(groupKey(session), pair.stereoGroup)
        assertEquals(a.device.host, pair.output(null).host)
        assertEquals(b.device.host, pair.output(b.identity).host)
        val different = speaker("C", 4, true, "new-session", pairId = base.dropLast(1) + "d")
        assertEquals(2, speakerChoices(listOf(a, different)).size)
    }

    @Test fun rejectsAmbiguousCompositeGroups() {
        val active = speaker("A", 2, true, session)
        val idle = speaker("B", 3, true, "$base+0")
        for (other in listOf(
            speaker("B", 3, true, "$base+0", label = "卧室"),
            speaker("B", 3, true, "$base+0", model = "AudioAccessory6,1"),
            speaker("B", 3, true, "${base.dropLast(1)}d+0"),
            speaker("B", 3, true, session.dropLast(1) + "2"),
            speaker("B", 3, true, "$base+0+extra")
        )) assertEquals(2, speakerChoices(listOf(active, other)).size)
        assertEquals(3, speakerChoices(listOf(active, idle, speaker("C", 4, true, session))).size)
    }

    @Test fun splitPreservesSignedSamplesAndOverwritesBothOutputs() {
        val l = shortArrayOf(-32768, 32767, 42, -99, 0, 0)
        val r = ShortArray(l.size) { 123 }
        splitStereo(l, r)
        assertArrayEquals(shortArrayOf(-32768, -32768, 42, 42, 0, 0), l)
        assertArrayEquals(shortArrayOf(32767, 32767, -99, -99, 0, 0), r)
    }

    @Test fun stereoToneAlternatesEverySecond() {
        val tone = TestTone(stereo = true)
        repeat(3) { second ->
            val left = tone.next(44100)
            val right = ShortArray(left.size)
            splitStereo(left, right)
            assertEquals(second != 1, left.any { it != 0.toShort() })
            assertEquals(second == 1, right.any { it != 0.toShort() })
        }
    }
}
