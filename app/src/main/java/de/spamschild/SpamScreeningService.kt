package de.spamschild

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService

class SpamScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val builder = CallResponse.Builder()
        try {
            if (callDetails.callDirection == Call.Details.DIRECTION_INCOMING) {
                val number = callDetails.handle?.schemeSpecificPart ?: ""
                // STIR/SHAKEN: Status 2 = Prüfung fehlgeschlagen (Android 11+)
                val failed = Build.VERSION.SDK_INT >= 30 && callDetails.callerNumberVerificationStatus == 2
                val store = Store(this)
                val r = store.evaluate(number, failed)
                store.logCall(if (number.isEmpty()) "" else Store.normalize(number), r.verdict, r.reason)

                if (r.verdict == Verdict.BLOCK) {
                    builder.setDisallowCall(true).setRejectCall(true).setSkipNotification(true)
                } else if (r.verdict == Verdict.UNSURE && store.silenceUnsure) {
                    builder.setSilenceCall(true)
                }
            }
        } catch (e: Exception) {
            // Im Zweifel Anruf durchlassen
        }
        respondToCall(callDetails, builder.build())
    }
}
