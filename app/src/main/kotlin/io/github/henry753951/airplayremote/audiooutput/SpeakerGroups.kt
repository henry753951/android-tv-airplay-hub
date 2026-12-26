package io.github.henry753951.airplayremote.audiooutput

import io.github.henry753951.airplayremote.audiooutput.protocol.AirplayDevice

// Only normalize the two composite gid formats observed on HomePod pairs.
private const val UUID_PATTERN = "[a-fA-F0-9]{8}-(?:[a-fA-F0-9]{4}-){3}[a-fA-F0-9]{12}"
private val compositeGroup = Regex("($UUID_PATTERN)\\+(?:0|1\\+$UUID_PATTERN)")
private val stereoId = Regex(UUID_PATTERN)

internal fun groupKey(group: String): String =
    compositeGroup.matchEntire(group)?.let { "pair:${it.groupValues[1].lowercase()}" } ?: group

internal class SpeakerRecord(val device: AirplayDevice, txt: Map<String, ByteArray>) {
    private fun Map<String, ByteArray>.text(key: String) = get(key)?.decodeToString()?.trim().orEmpty()
    val model = txt.text("model")
    val group = txt.text("gid")
    val pairId = txt.text("tsid").lowercase().takeIf { stereoId.matches(it) && it.any { c -> c != '0' && c != '-' } }
    val key = pairId?.let { "pair:$it" } ?: groupKey(group)
    val label = txt.text("gpn")
    val leader = txt.text("igl") == "1"
    val identity = txt.text("deviceid").lowercase().ifEmpty { "host:${device.host}" }
}

internal class SpeakerChoice(
    val name: String,
    private val primary: SpeakerRecord,
    private val secondary: SpeakerRecord? = null
) {
    val stereoGroup = secondary?.key

    fun channels(savedLeft: String?): Pair<SpeakerRecord, SpeakerRecord>? {
        val peer = secondary ?: return null
        return if (savedLeft == peer.identity) peer to primary else primary to peer
    }

    fun output(savedLeft: String?): AirplayDevice {
        val (left, right) = channels(savedLeft) ?: return primary.device
        return left.device.copy(name = name, right = right.device)
    }
}

internal fun speakerChoices(records: Collection<SpeakerRecord>): List<SpeakerChoice> {
    val unique = records.distinctBy { it.device.host to it.device.port }
    val singles = unique.map { SpeakerChoice(it.device.name, it) }
    val names = singles.mapTo(mutableSetOf()) { it.name }
    val pairs = unique.filter {
        it.key.isNotBlank() && (it.model.startsWith("AudioAccessory") || it.model.startsWith("HomePod"))
    }.groupBy { it.key }.values.mapNotNull { members ->
        if (members.size != 2) return@mapNotNull null
        val (first, second) = members
        val sharedPair = first.pairId != null && first.pairId == second.pairId
        val a = when {
            first.leader != second.leader && (sharedPair || first.group == second.group) -> members.single { it.leader }
            // A split session can have two leaders. Prefer the active session for the default left.
            members.all { it.leader && compositeGroup.matches(it.group) } &&
                members.count { it.group.endsWith("+0") } == 1 -> members.single { !it.group.endsWith("+0") }
            sharedPair -> members.minBy { it.identity }
            else -> null
        } ?: return@mapNotNull null
        val b = if (a === first) second else first
        if (a.model != b.model || a.device.host == b.device.host ||
            a.label.isBlank() || a.label.length > 240 || a.label != b.label) return@mapNotNull null
        val base = "${a.label} (L+R)"
        var label = base
        var index = 2
        while (!names.add(label)) label = "$base ${index++}"
        SpeakerChoice(label, a, b)
    }
    return pairs + singles
}
