package com.klearly.app.data.remote

import android.util.Log

/** Logs unexpected failures. Injected so JVM unit tests don't hit `android.util.Log`. */
fun interface ErrorLogger {
    fun log(message: String, throwable: Throwable?)
}

class AndroidErrorLogger : ErrorLogger {
    override fun log(message: String, throwable: Throwable?) {
        Log.e(TAG, message, throwable)
    }

    private companion object {
        const val TAG = "Klearly"
    }
}
