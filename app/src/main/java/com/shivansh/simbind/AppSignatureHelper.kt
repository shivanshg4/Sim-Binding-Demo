package com.shivansh.simbind

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Arrays

object AppSignatureHelper {
    @SuppressLint("PackageManagerGetSignatures")
    @Suppress("DEPRECATION")
    fun getAppHash(context: Context): String {
        return try {
            val packageName = context.packageName
            val signatures = if (Build.VERSION.SDK_INT >= 28) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                ).signingInfo?.apkContentsSigners
            } else {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNATURES
                ).signatures
            }
            if (signatures.isNullOrEmpty()) return ""
            val appInfo = "$packageName ${signatures[0].toCharsString()}"
            val messageDigest = MessageDigest.getInstance("SHA-256")
            messageDigest.update(appInfo.toByteArray(StandardCharsets.UTF_8))
            val hashSignature = Arrays.copyOfRange(messageDigest.digest(), 0, 9)
            val base64Hash = Base64.encodeToString(hashSignature, Base64.NO_PADDING or Base64.NO_WRAP)
            base64Hash.substring(0, 11)
        } catch (e: Exception) {
            ""
        }
    }
}
