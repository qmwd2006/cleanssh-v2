package com.cleanssh.app.ssh.v2

import android.content.Context
import android.util.Base64
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.SecurityUtils
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.crypto.util.PublicKeyFactory
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.Security
import java.security.interfaces.ECPublicKey
import java.util.Locale

/** SSH key generation, public-key rendering and parsing for the credential editor. */
internal object SshKeyTools {
    private val lock = Any()

    data class Generated(val privateKey: String, val publicKey: String)

    /** Keeps sshj and BouncyCastle key handling consistent with [SshChain]. */
    fun installBouncyCastle() {
        synchronized(lock) {
            val modern = "org.bouncycastle.jce.provider.BouncyCastleProvider"
            val current = Security.getProvider("BC")
            if (current?.javaClass?.name != modern) {
                if (current != null) Security.removeProvider("BC")
                val added = Security.addProvider(BouncyCastleProvider())
                check(
                    added != -1 ||
                        Security.getProvider("BC")?.javaClass?.name == modern,
                ) {
                    "cannot install the BouncyCastle provider"
                }
            }
            SecurityUtils.setSecurityProvider("BC")
        }
    }

    /** Generates an RSA-3072 key and OpenSSH-encoded private/public text. */
    fun generate(): Generated {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
        val privateInfo = PrivateKeyInfo.getInstance(pair.private.encoded)
        val privateParameter = PrivateKeyFactory.createKey(privateInfo)
        val encoded = OpenSSHPrivateKeyUtil.encodePrivateKey(privateParameter)
        val privateKey = buildString {
            append("-----BEGIN OPENSSH PRIVATE KEY-----\n")
            append(Base64.encodeToString(encoded, Base64.NO_WRAP))
            append("\n-----END OPENSSH PRIVATE KEY-----\n")
        }
        return Generated(privateKey, publicKeyLine(pair.public))
    }

    fun publicKeyLine(publicKey: PublicKey): String {
        val parameter = PublicKeyFactory.createKey(publicKey.encoded)
        val blob = OpenSSHPublicKeyUtil.encodePublicKey(parameter)
        return "${keyType(publicKey)} ${Base64.encodeToString(blob, Base64.NO_WRAP)}"
    }

    /** Parses an imported private key and returns its authorized_keys public line. */
    fun publicKeyFromPrivate(context: Context, privateKey: String, passphrase: String?): String? {
        installBouncyCastle()
        val file = File.createTempFile("cleanssh-import-", ".key", context.cacheDir)
        return try {
            file.writeText(privateKey)
            file.setReadable(false, false)
            file.setReadable(true, true)
            SSHClient().use { client ->
                val provider = if (passphrase.isNullOrEmpty()) {
                    client.loadKeys(file.path)
                } else {
                    client.loadKeys(file.path, passphrase)
                }
                publicKeyLine(provider.public)
            }
        } catch (_: Exception) {
            null
        } finally {
            file.delete()
        }
    }

    private fun keyType(publicKey: PublicKey): String =
        when (publicKey.algorithm.uppercase(Locale.US)) {
            "RSA" -> "ssh-rsa"
            "ED25519", "EDDSA" -> "ssh-ed25519"
            "EC", "ECDSA" -> {
                val bits = (publicKey as? ECPublicKey)?.params?.order?.bitLength() ?: 256
                "ecdsa-sha2-nistp$bits"
            }
            else -> publicKey.algorithm.lowercase(Locale.US)
        }
}