package io.github.victor_von_pooh.mlmobile.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.KeyStore

/**
 * 本物の Android Keystore の暗号 ([KeystoreTokenCipher]) を調べる.
 *
 * Keystore は端末かエミュレータの上でしか動かないので, 単体テストでなく画面のテストと同じ場所 (androidTest) に置く.
 * アプリの本物の鍵を壊さないよう, テスト用の名前の鍵を使い, 終わったら消す.
 */
class KeystoreTokenCipherTest {
    private val alias = "ml_mobile_test_key"
    private val cipher = KeystoreTokenCipher(alias)

    @After
    fun deleteKey() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }

    @Test
    fun decryptsWhatItEncrypted() {
        val sealed = cipher.encrypt("secret-token")

        assertEquals("secret-token", cipher.decrypt(sealed))
        // 暗号文にトークンの文字がそのまま含まれていない
        assertFalse(String(sealed.cipherText).contains("secret-token"))
    }

    @Test
    fun usesANewIvForEachEncryption() {
        val first = cipher.encrypt("same-token")
        val second = cipher.encrypt("same-token")

        assertNotEquals(first.iv.toList(), second.iv.toList())
        assertNotEquals(first.cipherText.toList(), second.cipherText.toList())
    }

    @Test
    fun rejectsATamperedCipherText() {
        val sealed = cipher.encrypt("secret-token")
        val tampered = sealed.cipherText.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }

        assertThrows(TokenCipherException::class.java) { cipher.decrypt(SealedToken(sealed.iv, tampered)) }
    }

    @Test
    fun treatsAMalformedStoredValueAsPermanent() {
        val sealed = cipher.encrypt("secret-token")

        // 鍵は読めたが, 暗号文が短すぎる / IV の長さが合わない (保存した値が壊れている). もう一度読んでも同じ
        val shortCipherText = assertThrows(TokenCipherException::class.java) {
            cipher.decrypt(SealedToken(sealed.iv, byteArrayOf(1, 2, 3)))
        }
        assertEquals(true, shortCipherText.permanent)
        val badIv = assertThrows(TokenCipherException::class.java) {
            cipher.decrypt(SealedToken(byteArrayOf(1), sealed.cipherText))
        }
        assertEquals(true, badIv.permanent)
    }

    @Test
    fun failsWhenTheKeyIsGone() {
        val sealed = cipher.encrypt("secret-token")
        // 端末の設定を戻したときのように, 鍵が無くなった
        deleteKey()

        assertThrows(TokenCipherException::class.java) { cipher.decrypt(sealed) }
        // 復号が鍵を作り直してしまうと, 後で別の鍵で読めなくなるので, 作り直さないことも確認する
        assertFalse(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(alias))
    }

    @Test
    fun concurrentFirstUseCreatesOnlyOneKey() {
        // 鍵が無い状態で, 複数のスレッドが同時に暗号にする. lock が無いと別々の鍵ができ, 先の暗号文が読めなくなる
        deleteKey()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        try {
            val sealed = (1..16).map { n -> pool.submit<SealedToken> { cipher.encrypt("token-$n") } }.map { it.get() }

            sealed.forEachIndexed { index, s -> assertEquals("token-${index + 1}", cipher.decrypt(s)) }
        } finally {
            pool.shutdown()
        }
    }
}
