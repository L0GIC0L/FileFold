package io.github.l0gic0l.filefold.remote

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream

/** What the drive dialog shows about a private key. */
data class SshKeyInfo(
    /** "ssh-ed25519", "ssh-rsa"… */
    val type: String,
    /** "SHA256:…", as `ssh-keygen -l` prints it; empty while a locked key hides it. */
    val fingerprint: String,
    /** The line to add to the server's ~/.ssh/authorized_keys; empty while a locked key hides it. */
    val publicKey: String,
    /** True when the key needs a passphrase and the one given does not open it. */
    val locked: Boolean,
)

/** Reading and making the private keys used to sign in to SFTP drives. */
object SshKeys {

    /** No real private key comes near this; it stops a wrongly picked video from being read whole. */
    const val MAX_LENGTH = 64 * 1024

    init {
        // JSch picks Java's own Ed25519 where the runtime has one. Naming Bouncy Castle's keeps
        // Android and the unit tests on the same code.
        JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
        JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
    }

    fun newJSch() = JSch()

    /** Reads an OpenSSH, PEM or PuTTY private key, or returns null when [text] is not one. */
    fun inspect(text: String, passphrase: String): SshKeyInfo? {
        val pair = try {
            KeyPair.load(newJSch(), normalize(text).toByteArray(), null)
        } catch (_: Exception) {
            return null
        }
        return try {
            val open = !pair.isEncrypted || (passphrase.isNotEmpty() && pair.decrypt(passphrase))
            val blob = runCatching { pair.publicKeyBlob }.getOrNull()
            SshKeyInfo(
                type = runCatching { pair.keyTypeString }.getOrNull().orEmpty().ifBlank { "SSH key" },
                fingerprint = blob?.let(HostKeyCheck::fingerprintOf).orEmpty(),
                publicKey = if (blob == null) "" else publicLine(pair),
                locked = !open,
            )
        } catch (_: Exception) {
            null
        } finally {
            pair.dispose()
        }
    }

    /** Makes a new Ed25519 key and returns its private half, in OpenSSH's format. */
    fun generate(): String {
        val pair = KeyPair.genKeyPair(newJSch(), KeyPair.ED25519)
        try {
            pair.publicKeyComment = COMMENT
            return ByteArrayOutputStream().also { pair.writeOpenSSHv1PrivateKey(it, null) }.toString("UTF-8")
        } finally {
            pair.dispose()
        }
    }

    /** Pasting often loses the last line break or brings Windows ones, which key readers trip over. */
    fun normalize(text: String): String = text.replace("\r\n", "\n").trim() + "\n"

    private fun publicLine(pair: KeyPair): String {
        val comment = pair.publicKeyComment?.takeIf { it.isNotBlank() } ?: COMMENT
        return ByteArrayOutputStream().also { pair.writePublicKey(it, comment) }.toString("UTF-8").trim()
    }

    private const val COMMENT = "filefold"
}
