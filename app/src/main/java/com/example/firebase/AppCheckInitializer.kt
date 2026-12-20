package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val HAS_HARNESS_TOKEN_KEY = "com.example.myra.HAS_HARNESS_DEBUG_TOKEN"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

internal enum class AppCheckProviderChoice {
    DEBUG_HARNESS_INTENT,
    DEBUG_HARNESS_PERSISTED,
    RECAPTCHA,
    DEBUG_FALLBACK
}

internal fun resolveAppCheckProviderChoice(
    isDebugBuild: Boolean,
    hasIntentDebugToken: Boolean,
    hasPersistedHarnessToken: Boolean,
    hasRecaptchaSiteKey: Boolean
): AppCheckProviderChoice = when {
    !isDebugBuild -> AppCheckProviderChoice.RECAPTCHA
    hasIntentDebugToken -> AppCheckProviderChoice.DEBUG_HARNESS_INTENT
    hasPersistedHarnessToken -> AppCheckProviderChoice.DEBUG_HARNESS_PERSISTED
    hasRecaptchaSiteKey -> AppCheckProviderChoice.RECAPTCHA
    else -> AppCheckProviderChoice.DEBUG_FALLBACK
}

@Volatile
private var appCheckInitialized = false

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val incomingToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim().orEmpty()
        if (appCheckInitialized && incomingToken.isEmpty()) {
            return
        }
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val resId = context.resources.getIdentifier(
            RECAPTCHA_SITE_KEY_RES,
            "string",
            context.packageName
        )
        val recaptchaSiteKey = if (resId != 0) context.getString(resId).trim() else ""

        if (BuildConfig.DEBUG) {
            val debugToken = incomingToken.ifEmpty { null }
            val persistenceKey = runCatching { FirebaseApp.getInstance().persistenceKey }
                .getOrDefault("default")
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )

            if (!debugToken.isNullOrEmpty()) {
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .putBoolean(HAS_HARNESS_TOKEN_KEY, true)
                    .commit()
                Log.d(TAG, "App Check debug secret configured from harness intent.")
            }

            val hasPersistedHarnessToken = prefs.getBoolean(HAS_HARNESS_TOKEN_KEY, false) &&
                !prefs.getString(DEBUG_SECRET_KEY, null).isNullOrBlank()

            val choice = resolveAppCheckProviderChoice(
                isDebugBuild = true,
                hasIntentDebugToken = !debugToken.isNullOrEmpty(),
                hasPersistedHarnessToken = hasPersistedHarnessToken,
                hasRecaptchaSiteKey = recaptchaSiteKey.isNotBlank()
            )

            when (choice) {
                AppCheckProviderChoice.DEBUG_HARNESS_INTENT,
                AppCheckProviderChoice.DEBUG_HARNESS_PERSISTED -> {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                    Log.d(TAG, "DebugAppCheckProviderFactory installed ($choice).")
                }
                AppCheckProviderChoice.RECAPTCHA -> {
                    val recaptchaInstalled = runCatching {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            RecaptchaAppCheckProviderFactory.getInstance(recaptchaSiteKey)
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Recaptcha AppCheck unavailable in debug build, falling back to Debug provider", err)
                    }.isSuccess

                    if (recaptchaInstalled) {
                        Log.d(TAG, "RecaptchaAppCheckProviderFactory installed for sideloaded debug build.")
                    } else {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance()
                        )
                        Log.d(TAG, "DebugAppCheckProviderFactory installed after reCAPTCHA fallback.")
                    }
                }
                AppCheckProviderChoice.DEBUG_FALLBACK -> {
                    Log.w(TAG, "No harness debug token or reCAPTCHA site key; using DebugAppCheckProviderFactory.")
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                }
            }
        } else {
            if (recaptchaSiteKey.isNotBlank()) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(recaptchaSiteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                Log.e(TAG, "recaptcha_site_key string resource is missing or blank.")
            }
        }
        appCheckInitialized = true
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
