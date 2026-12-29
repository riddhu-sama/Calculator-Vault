package com.calculatorvault.app.core

import java.util.Arrays

object SensitiveBuffer {
    fun clear(bytes: ByteArray?) {
        if (bytes != null) {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    fun clear(chars: CharArray?) {
        if (chars != null) {
            Arrays.fill(chars, '\u0000')
        }
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) {
            return false
        }
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }

    fun constantTimeEquals(a: CharArray, b: CharArray): Boolean {
        if (a.size != b.size) {
            return false
        }
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    inline fun <T> useBytes(bytes: ByteArray, block: (ByteArray) -> T): T {
        return try {
            block(bytes)
        } finally {
            clear(bytes)
        }
    }

    inline fun <T> useChars(chars: CharArray, block: (CharArray) -> T): T {
        return try {
            block(chars)
        } finally {
            clear(chars)
        }
    }
}
