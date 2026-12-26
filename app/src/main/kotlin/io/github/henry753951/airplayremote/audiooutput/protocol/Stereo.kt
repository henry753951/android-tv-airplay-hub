package io.github.henry753951.airplayremote.audiooutput.protocol

// Keep each receiver's negotiated two-channel format, even if it downmixes to mono.
internal fun splitStereo(left: ShortArray, right: ShortArray) {
    require(left !== right && left.size == right.size && left.size % 2 == 0)
    for (i in left.indices step 2) {
        right[i] = left[i + 1]
        right[i + 1] = right[i]
        left[i + 1] = left[i]
    }
}
