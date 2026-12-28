/* SPDX-License-Identifier: GPL-3.0-or-later
 * Kotlin port of captdriver hiscoa-compress.c (Alexey Galakhov, 2013).
 * Retains original Hi-SCoA code words, XOR, origins, and band ending.
 */
package dev.arib.canonpocket.driver

object NativeCodec {
    private val loaded = runCatching { System.loadLibrary("pocketcodec") }.isSuccess
    external fun compressNative(input: ByteArray, stride: Int, lines: Int): ByteArray?
    fun compress(input: ByteArray, stride: Int, lines: Int): ByteArray {
        require(stride in 8..2048 && lines in 1..160 && input.size == stride * lines)
        return if (loaded) compressNative(input, stride, lines) ?: error("Native codec failed")
        else HiScoa.compress(input, stride, lines)
    }
}
object HiScoa {
    val parameters get() = byteArrayOf(1,4,1,1,0,-7,0,0)
    fun compress(input: ByteArray, stride: Int, lines: Int): ByteArray {
        require(stride in 8..2048 && lines in 1..160 && input.size == stride * lines)
        val output = ByteArray(input.size * 2 + 16)
        var bits = 0
        fun push(v: Int, count: Int) {
            repeat(count) { i ->
                val index = bits / 8
                require(index < output.size)
                val bit = 7 - bits % 8
                val value = ((v ushr (count - 1 - i)) xor (0x43 ushr bit)) and 1
                output[index] = (output[index].toInt() or (value shl bit)).toByte()
                bits++
            }
        }
        val origin = intArrayOf(stride,0,stride-7,1,0,4)
        val cache = ArrayList<Byte>(16)
        var pos = 0
        while (pos < input.size) {
            var bestLen = 0; var bestCmd = 0
            for (cmd in origin.indices) {
                val diff = origin[cmd]
                if (diff <= 0 || pos < diff) continue
                var length = 0
                val limit = minOf(input.size-pos, stride-pos%stride, 639)
                while (length < limit && input[pos+length] == input[pos+length-diff]) length++
                if (length > bestLen) { bestLen=length; bestCmd=cmd }
            }
            if (bestLen > 1) {
                var len = bestLen
                if (len > 127) {
                    val value = len/128
                    val n = 31-Integer.numberOfLeadingZeros(value)
                    push(0xfc,8); push(n,2); push(value.inv(),n); len %= 128
                }
                push(-2,bestCmd+1)
                if (bestCmd == 2) push(0,1)
                when(len) {
                    0 -> push(0x3f,6); 1 -> push(0,2); 2 -> push(3,3); 3 -> push(2,3)
                    else -> { val n=31-Integer.numberOfLeadingZeros(len); push(-2,n); push(len.inv(),n) }
                }
                if(bestCmd==2) { val t=origin[2]; origin[2]=origin[0]; origin[0]=t }
                if(bestCmd==5) { val t=origin[5]; origin[5]=origin[3]; origin[3]=t }
                pos+=bestLen
            } else {
                val byte=input[pos++]
                val i=cache.indexOf(byte)
                if(i>=0) { cache.removeAt(i); push(0x20 or (15-i),6) }
                else { if(cache.size==16)cache.removeAt(15); if(byte.toInt()==0)push(0xfd,8) else push(0xd00 or (byte.toInt() and 255),12) }
                cache.add(0,byte)
            }
        }
        push(0xfe,8); push(0,2); push(-1,32-bits%32)
        return output.copyOf(bits/8)
    }
}
