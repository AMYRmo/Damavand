package com.amyrmo.damavand.lite

import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Fetch a server's leaf-certificate SHA-256 pin (1.0.6, PattNG P76,
 * CertificateFingerprintManager — but PattNG does the handshake in
 * native libv2ray, which Damavand's zedcore.aar does not expose, so
 * this is a plain-Kotlin TLS handshake instead).
 *
 * Trust-all on purpose: the point is to pin an untrusted /
 * self-signed certificate. The hash is the leaf certificate's DER
 * bytes, hex lowercase.
 *
 * Limitation: Hysteria2 serves its certificate over QUIC, not TCP —
 * this fetches the certificate the server presents on TCP 443,
 * which is the same certificate on the usual single-cert setups.
 * When the server presents a different cert on QUIC, the pin will
 * not match and the user must paste it by hand.
 */
object CertPinFetcher {
    fun fetchSha256(host: String, port: Int, sni: String?, timeoutMs: Int = 5000): String? {
        if (host.isBlank() || port !in 1..65535) return null
        return try {
            val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
            val ssl = SSLContext.getInstance("TLS")
            ssl.init(null, trustAll, SecureRandom())
            val socket = ssl.socketFactory.createSocket() as SSLSocket
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val params = SSLParameters()
            val serverName = sni?.takeIf { it.isNotBlank() } ?: host
            params.serverNames = listOf(SNIHostName(serverName))
            socket.sslParameters = params
            socket.startHandshake()
            val cert = socket.session.peerCertificates.firstOrNull() as? X509Certificate
                ?: return null
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            socket.close()
            digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        } catch (_: Exception) {
            null
        }
    }
}
