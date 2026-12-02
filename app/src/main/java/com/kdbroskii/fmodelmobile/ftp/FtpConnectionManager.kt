package com.kdbroskii.fmodelmobile.ftp

import com.kdbroskii.fmodelmobile.parser.ByteSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Duration

data class FtpCredentials(
    val host: String,
    val port: Int = 2121,
    val username: String? = null,
    val password: String? = null
)

sealed class FtpConnectionResult {
    data class Success(val supportsRestart: Boolean) : FtpConnectionResult()
    data class Failure(val message: String) : FtpConnectionResult()
}

/** The server answered, but not with what we needed (permission denied, missing file, ...). */
class FtpReplyException(message: String) : IOException(message)

/**
 * One shared, strictly read-only FTP connection to the PS4.
 *
 * Only these operations exist: connect, log in, list a directory, and read a byte range of a
 * file (RETR with a restart offset). There is no upload, delete, rename, move, or any other
 * command that changes the console. All access is serialised through a lock because a single
 * FTP control connection cannot run two commands at once.
 */
class FtpConnectionManager {

    private val lock = Mutex()
    private var client: FTPClient? = null
    private var credentials: FtpCredentials? = null

    @Volatile private var needsReconnect = false
    @Volatile var supportsRestart: Boolean = true
        private set

    val isConnected: Boolean
        get() = client?.isConnected == true

    suspend fun connect(credentials: FtpCredentials): FtpConnectionResult = lock.withLock {
        withContext(Dispatchers.IO) {
            closeQuietly()
            try {
                val ftp = openClient(credentials)
                client = ftp
                this@FtpConnectionManager.credentials = credentials
                needsReconnect = false
                FtpConnectionResult.Success(supportsRestart)
            } catch (e: SocketTimeoutException) {
                FtpConnectionResult.Failure(
                    "Connection timed out. Make sure the PS4 and this device are on the same network and the IP address is correct."
                )
            } catch (e: IOException) {
                FtpConnectionResult.Failure(e.message ?: "Could not connect to the PS4.")
            }
        }
    }

    suspend fun disconnect() {
        lock.withLock {
            withContext(Dispatchers.IO) {
                closeQuietly()
                credentials = null
            }
        }
    }

    /**
     * Runs [block] with exclusive use of the FTP client on an IO thread. If the connection has
     * dropped, it reconnects once with the saved credentials and retries.
     */
    suspend fun <T> useClient(block: (FTPClient) -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            if (needsReconnect) reconnectOrThrow(null)
            try {
                block(requireClient())
            } catch (e: FtpReplyException) {
                throw e
            } catch (e: IOException) {
                reconnectOrThrow(e)
                block(requireClient())
            }
        }
    }

    /**
     * Reads up to [length] bytes starting at [offset] without downloading the rest of the file.
     * Used to read archive footers and indexes from multi-gigabyte containers.
     */
    suspend fun readRange(path: String, offset: Long, length: Int): ByteArray {
        require(offset >= 0) { "offset must not be negative" }
        if (length <= 0) return ByteArray(0)
        if (offset > 0 && !supportsRestart) {
            throw FtpReplyException(
                "This FTP server does not support reading from the middle of a file (REST), so large archives cannot be indexed over it."
            )
        }
        return useClient { ftp ->
            ftp.setRestartOffset(offset)
            val stream = ftp.retrieveFileStream(path)
                ?: throw FtpReplyException("The PS4 refused to send \"$path\" (${ftp.replyString.trim()}).")
            val buffer = ByteArray(length)
            var read = 0
            try {
                while (read < length) {
                    val n = stream.read(buffer, read, length - read)
                    if (n < 0) break
                    read += n
                }
            } finally {
                try { stream.close() } catch (_: IOException) { }
                try {
                    ftp.completePendingCommand()
                } catch (_: IOException) {
                    // The server may still be mid-transfer after an early close; start fresh next time.
                    needsReconnect = true
                }
            }
            if (read < length) buffer.copyOf(read) else buffer
        }
    }

    private fun requireClient(): FTPClient =
        client ?: throw FtpReplyException("Not connected to the PS4. Open the Connect tab first.")

    private fun reconnectOrThrow(cause: IOException?) {
        val creds = credentials
            ?: throw (cause ?: FtpReplyException("Not connected to the PS4. Open the Connect tab first."))
        closeQuietly()
        try {
            client = openClient(creds)
            needsReconnect = false
        } catch (e: IOException) {
            throw FtpReplyException("The connection to the PS4 was lost and could not be restored: ${e.message}")
        }
    }

    private fun openClient(c: FtpCredentials): FTPClient {
        val ftp = FTPClient()
        ftp.connectTimeout = 8_000
        ftp.controlEncoding = "UTF-8"
        try {
            ftp.connect(c.host, c.port)
            ftp.soTimeout = 30_000
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) {
                throw FtpReplyException(
                    "The PS4 refused the connection (FTP reply ${ftp.replyCode}). Check that the GoldHEN FTP server is running and the IP and port are correct."
                )
            }
            val user = c.username?.takeIf { it.isNotBlank() } ?: "anonymous"
            if (!ftp.login(user, c.password ?: "")) {
                throw FtpReplyException(
                    "Login was rejected by the FTP server. If it needs no credentials, leave username and password blank."
                )
            }
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            ftp.setDataTimeout(Duration.ofSeconds(30))
            ftp.bufferSize = 64 * 1024
            val restReply = ftp.sendCommand("REST", "0")
            supportsRestart = FTPReply.isPositiveIntermediate(restReply)
            return ftp
        } catch (e: IOException) {
            try { if (ftp.isConnected) ftp.disconnect() } catch (_: IOException) { }
            throw e
        }
    }

    private fun closeQuietly() {
        val c = client
        client = null
        if (c != null) {
            try {
                if (c.isConnected) {
                    try { c.logout() } catch (_: IOException) { }
                    c.disconnect()
                }
            } catch (_: IOException) { }
        }
    }
}

/** A file on the PS4 exposed as random-access bytes, read lazily over FTP. */
class FtpByteSource(
    private val ftp: FtpConnectionManager,
    private val path: String,
    override val size: Long
) : ByteSource {
    override suspend fun read(offset: Long, length: Int): ByteArray = ftp.readRange(path, offset, length)
}
