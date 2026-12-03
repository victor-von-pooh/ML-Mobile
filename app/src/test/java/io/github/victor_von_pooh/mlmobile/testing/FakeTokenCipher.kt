package io.github.victor_von_pooh.mlmobile.testing

import io.github.victor_von_pooh.mlmobile.data.SealedToken
import io.github.victor_von_pooh.mlmobile.data.TokenCipher
import io.github.victor_von_pooh.mlmobile.data.TokenCipherException

/**
 * Android Keystore を使わない偽の暗号 (単体テストは端末なしの JVM で動くため).
 *
 * 本物の暗号ではなく, 平文の文字の順を逆にして `enc:` を付けただけ. 保存の形が「平文でない」ことと,
 * IV が暗号ごとに新しいことを確認するのに足りるよう, IV は呼ぶたびに数を 1 つ進めて作る.
 *
 * @property keyLost 真にすると鍵が無くなった状態になり, 復号が失敗する (端末の設定を戻した場合の代わり)
 * @property failEncrypt 真にすると暗号にするのが失敗する
 */
class FakeTokenCipher : TokenCipher {
    var keyLost = false
    var failEncrypt = false

    /** 真にすると復号が一時の不具合で失敗する (直る見込みがある失敗. 保存した値を消してはいけない). */
    var decryptFailsTemporarily = false
    private var counter = 0

    override fun encrypt(plainText: String): SealedToken {
        if (failEncrypt) throw TokenCipherException("暗号にできない", permanent = false)
        counter += 1
        return SealedToken("iv$counter".toByteArray(), (PREFIX + plainText.reversed()).toByteArray())
    }

    override fun decrypt(sealed: SealedToken): String {
        if (keyLost) throw TokenCipherException("鍵が無い", permanent = true)
        if (decryptFailsTemporarily) throw TokenCipherException("一時の不具合", permanent = false)
        val text = String(sealed.cipherText)
        if (!text.startsWith(PREFIX)) throw TokenCipherException("暗号文が壊れている", permanent = true)
        return text.removePrefix(PREFIX).reversed()
    }

    private companion object {
        const val PREFIX = "enc:"
    }
}
