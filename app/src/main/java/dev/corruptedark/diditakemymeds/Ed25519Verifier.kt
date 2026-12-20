/*
 * Did I Take My Meds? is a FOSS app to keep track of medications
 * GPL-3.0-or-later
 */

package dev.corruptedark.diditakemymeds

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Pure-Kotlin RFC 8032 Ed25519 signature verifier working identically from Android API 21 to 35+
 * and JVM unit tests with zero external crypto dependencies.
 */
object Ed25519Verifier {

    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    private val TWO = BigInteger.valueOf(2)
    private val THREE = BigInteger.valueOf(3)
    private val FOUR = BigInteger.valueOf(4)
    private val FIVE = BigInteger.valueOf(5)
    private val EIGHT = BigInteger.valueOf(8)

    // d = -121665 / 121666 mod p
    private val D = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P))
        .mod(P)

    // sqrt(-1) mod p = 2^((p-1)/4) mod p
    private val I = TWO.modPow(P.subtract(BigInteger.ONE).divide(FOUR), P)

    private val BY = FOUR.multiply(FIVE.modInverse(P)).mod(P)
    private val BX = recoverX(BY, 0)!!
    private val BASE = Point(BX, BY, BigInteger.ONE, BX.multiply(BY).mod(P))
    private val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    private data class Point(
        val x: BigInteger,
        val y: BigInteger,
        val z: BigInteger,
        val t: BigInteger
    )

    fun verify(publicKey32: ByteArray, message: ByteArray, signature64: ByteArray): Boolean {
        if (publicKey32.size != 32 || signature64.size != 64) return false

        val aPoint = decodePoint(publicKey32) ?: return false
        val rBytes = signature64.copyOfRange(0, 32)
        val sBytes = signature64.copyOfRange(32, 64)

        val rPoint = decodePoint(rBytes) ?: return false
        val s = decodeLittleEndian(sBytes)
        if (s < BigInteger.ZERO || s >= L) return false

        val digest = MessageDigest.getInstance("SHA-512").apply {
            update(rBytes)
            update(publicKey32)
            update(message)
        }.digest()
        val k = decodeLittleEndian(digest).mod(L)

        // RFC 8032 cofactored verification: [8][S]B == [8]R + [8][k]A
        val lhs = scalarMul(BASE, s)
        val rhs = pointAdd(rPoint, scalarMul(aPoint, k))
        return pointsEqual(scalarMul(lhs, EIGHT), scalarMul(rhs, EIGHT))
    }

    private fun decodeLittleEndian(bytes: ByteArray): BigInteger {
        val be = ByteArray(bytes.size + 1)
        for (i in bytes.indices) {
            be[bytes.size - i] = bytes[i]
        }
        return BigInteger(be)
    }

    private fun decodePoint(encoded: ByteArray): Point? {
        if (encoded.size != 32) return null
        val copy = encoded.copyOf()
        val xSign = (copy[31].toInt() ushr 7) and 1
        copy[31] = (copy[31].toInt() and 0x7F).toByte()
        val y = decodeLittleEndian(copy)
        if (y >= P) return null
        val x = recoverX(y, xSign) ?: return null
        return Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private fun recoverX(y: BigInteger, sign: Int): BigInteger? {
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        if (v == BigInteger.ZERO) return null
        val x2 = u.multiply(v.modInverse(P)).mod(P)
        if (x2 == BigInteger.ZERO) {
            return if (sign == 1) null else BigInteger.ZERO
        }
        var x = x2.modPow(P.add(THREE).divide(EIGHT), P)
        if (x.multiply(x).subtract(x2).mod(P) != BigInteger.ZERO) {
            x = x.multiply(I).mod(P)
        }
        if (x.multiply(x).subtract(x2).mod(P) != BigInteger.ZERO) {
            return null
        }
        if (x.testBit(0) != (sign == 1)) {
            x = P.subtract(x).mod(P)
        }
        return x
    }

    private fun pointAdd(p1: Point, p2: Point): Point {
        val a = p1.y.subtract(p1.x).multiply(p2.y.subtract(p2.x)).mod(P)
        val b = p1.y.add(p1.x).multiply(p2.y.add(p2.x)).mod(P)
        val c = TWO.multiply(p1.t).multiply(p2.t).multiply(D).mod(P)
        val d = TWO.multiply(p1.z).multiply(p2.z).mod(P)
        val e = b.subtract(a).mod(P)
        val f = d.subtract(c).mod(P)
        val g = d.add(c).mod(P)
        val h = b.add(a).mod(P)
        return Point(
            x = e.multiply(f).mod(P),
            y = g.multiply(h).mod(P),
            z = f.multiply(g).mod(P),
            t = e.multiply(h).mod(P)
        )
    }

    private fun scalarMul(point: Point, scalar: BigInteger): Point {
        var result = IDENTITY
        var addend = point
        for (bit in 0 until scalar.bitLength()) {
            if (scalar.testBit(bit)) {
                result = pointAdd(result, addend)
            }
            addend = pointAdd(addend, addend)
        }
        return result
    }

    private fun pointsEqual(p1: Point, p2: Point): Boolean {
        val xEq = p1.x.multiply(p2.z).subtract(p2.x.multiply(p1.z)).mod(P) == BigInteger.ZERO
        val yEq = p1.y.multiply(p2.z).subtract(p2.y.multiply(p1.z)).mod(P) == BigInteger.ZERO
        return xEq && yEq
    }
}
