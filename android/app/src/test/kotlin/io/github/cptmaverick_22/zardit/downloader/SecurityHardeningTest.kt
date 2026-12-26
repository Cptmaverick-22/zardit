package io.github.cptmaverick_22.zardit.downloader

import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityHardeningTest {

    private fun resolveAndroidRoot(): File {
        val candidates = listOf(
            File("."),
            File("android"),
            File(".."),
        )
        return candidates.first { File(it, "app/src/main/AndroidManifest.xml").isFile }
    }

    @Test
    fun platformDefaultTrustManager_rejectsUntrustedSelfSignedCertificate() {
        val certDer = Base64.getDecoder().decode(
            "MIIC4zCCAcugAwIBAgIIc/qUuTPGc84wDQYJKoZIhvcNAQEMBQAwIDEeMBwGA1UEAxMVdW50cnVzdGVkLmV4YW1wbGUuY29tMB4XDTI2MTIxNDE0NTQyOFoXDTM2MTIxMTE0NTQyOFowIDEeMBwGA1UEAxMVdW50cnVzdGVkLmV4YW1wbGUuY29tMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA9LVq4zshkr0wzlHw3fCtnGEjY78xTMorq71c+GbYQOXrQvZTgbpq+CafLLOkdxE4zaaWOOUoBmIc+Ma8n4NR+1W8VZvrtCmn7Ou8B8KenQopmDGkR/ugGo+eVlq4fbpfuklZL/kOu/ASMCo4Ry8mgIOIGCvljfQ3MzkRS/e27TNZvpNZ6YR9YcFaIDtheoeibfuPmxnbPFAwN9KsM5zR5maQ1YDRRZJ+6jH23SYsh7HGby6nZ96fYkvhv8wxUxoiXMOcny3rX/Z3HgvDO0vRGreNNBuIh0vVO1jmVDintTNlJJCxUfr1i0dxMh/jfmFpLT0qqzxSKZycSqg/XPgMVQIDAQABoyEwHzAdBgNVHQ4EFgQULuF72Z6FqIH7LoS8S7nXukpG5TAwDQYJKoZIhvcNAQEMBQADggEBADby3Htuqaxpl06GXQgPa6Q4HFWHUwUDaX4AXn2viIswYLo9Y9qPHPIO5ncaSWgMt1AcZOPltozEovqKhiar4irUf3bSASeTQ3wV/Myr7EvACMhgfjExZYj3LvxAjwxK1JJ+gHe4k0bmb+BXhf0LgpX4avlVTwe8VFzOEVTL2FA9uuHDpPLXlBBQqQqUx1t5+4ScZ/DCmharwvSEX/2aOSy27PIH3wUhsUPeQ5kxEoHuE7aHLnDlbMyHEfvFykrV+Geausyr1+eAXfKHMCbMsvZYbeQIAsiejFzCKbQ/5w0Ckh1pGMJFwUYlczWJHvTgSDl8I/eOgMKXOeqWgzA7dKQ=",
        )
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(certDer.inputStream()) as X509Certificate

        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        val x509Tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()

        var rejected = false
        try {
            x509Tm.checkServerTrusted(arrayOf(cert), "RSA")
        } catch (_: CertificateException) {
            rejected = true
        }
        assertTrue("Default X509TrustManager must reject self-signed untrusted certs", rejected)

        val sslCtx = SSLContext.getInstance("TLS")
        sslCtx.init(null, arrayOf(x509Tm), null)
        assertTrue(sslCtx.socketFactory != null)
        val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
        val fakeSession = sslCtx.createSSLEngine("wrong.example.com", 443).session
        assertFalse(
            "Default HostnameVerifier must reject mismatched hostnames",
            verifier.verify("wrong.example.com", fakeSession),
        )
    }

    @Test
    fun appManifestAndSecurityXmls_enforcePrivacyAndLeastPrivilege() {
        val root = resolveAndroidRoot()
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val nsc = File(root, "app/src/main/res/xml/network_security_config.xml").readText()
        val filePaths = File(root, "app/src/main/res/xml/file_paths.xml").readText()
        val filePathsV29 = File(root, "app/src/main/res/xml-v29/file_paths.xml").readText()
        val backupRules = File(root, "app/src/main/res/xml/backup_rules.xml").readText()
        val dataExtraction = File(root, "app/src/main/res/xml/data_extraction_rules.xml").readText()

        assertTrue(manifest.contains("""android:allowBackup="false""""))
        assertTrue(manifest.contains("""android:usesCleartextTraffic="false""""))
        assertTrue(manifest.contains("""android:networkSecurityConfig="@xml/network_security_config""""))
        assertTrue(manifest.contains("""android:maxSdkVersion="28""""))
        assertTrue(manifest.contains("""android:name=".service.DownloadService""""))
        assertTrue(manifest.contains("""android:exported="false""""))
        assertTrue(manifest.contains("""android:name=".QuickDownloadActivity""""))
        assertTrue(manifest.contains("""android:excludeFromRecents="true""""))
        assertTrue(manifest.contains("""android:noHistory="true""""))

        assertTrue(nsc.contains("""cleartextTrafficPermitted="false""""))
        assertTrue(nsc.contains("""<certificates src="system" />"""))
        assertFalse(nsc.contains("""<certificates src="user""""))

        assertFalse(filePaths.contains("<root-path"))
        assertFalse(filePaths.contains("<files-path"))
        assertFalse(filePaths.contains("<external-files-path"))
        assertFalse(filePaths.contains("""path="." """))
        assertFalse(filePaths.contains("""path="/""""))
        assertTrue(filePaths.contains("""path="Download/Zardit/""""))

        assertFalse(filePathsV29.contains("<external-path"))
        assertFalse(filePathsV29.contains("<root-path"))
        assertFalse(filePathsV29.contains("<files-path"))
        assertTrue(filePathsV29.contains("""path="app_updates/""""))

        assertTrue(backupRules.contains("""<exclude domain="root" path="." />"""))
        assertTrue(dataExtraction.contains("""<exclude domain="root" path="." />"""))
    }

    @Test
    fun zarditKotlinSources_containNoUnsafeSslOrJacksonTypingOrAddonSignatureBypass() {
        val root = resolveAndroidRoot()
        val mainKtFiles = File(root, "app/src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.toList()
        val addonKtFiles = File(root, "ffmpeg-addon/src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.toList()

        for (file in mainKtFiles + addonKtFiles) {
            val src = file.readText()
            assertFalse("${file.name} must not define X509TrustManager", src.contains("X509TrustManager"))
            assertFalse("${file.name} must not call enableDefaultTyping", src.contains("enableDefaultTyping"))
            assertFalse("${file.name} must not call activateDefaultTyping", src.contains("activateDefaultTyping"))
            assertFalse("${file.name} must not import Jackson", src.contains("com.fasterxml.jackson"))
            assertFalse("${file.name} must not override onReceivedSslError", src.contains("onReceivedSslError"))
            assertFalse("${file.name} must not define HostnameVerifier", src.contains("HostnameVerifier"))
            assertFalse("${file.name} must not bypass DiagnosticLog with android.util.Log", src.contains("android.util.Log"))
        }

        val providerSrc = File(
            root,
            "ffmpeg-addon/src/main/kotlin/io/github/cptmaverick_22/zardit/ffmpeg/FfmpegAddonProvider.kt",
        ).readText()
        assertTrue(providerSrc.contains("checkSignatures"))
        assertTrue(providerSrc.contains("isAllowedSharedUri"))
    }
}
