package com.Two.assistant.safety

object MoneyBlock {
    val BLOCKED_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp",                     // BHIM
        "com.dreamplug.androidapp",               // CRED
        "com.mobikwik_new",                       // MobiKwik
        "com.sbi.lotusintouch",                   // Yono SBI
        "com.snapwork.hdfc",                      // HDFC MobileBanking
        "com.csam.icici.bank.imobile",            // iMobile Pay
        "com.axis.mobile"                         // Axis Mobile
    )

    val NEVER_BLOCKED_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.google.android.youtube",
        "com.instagram.android",
        "com.facebook.katana",
        "com.android.chrome",
        "com.google.android.apps.maps"
    )

    fun isBlockedPackage(packageName: String): Boolean {
        if (NEVER_BLOCKED_PACKAGES.contains(packageName)) return false
        if (BLOCKED_PACKAGES.contains(packageName)) return true
        val lower = packageName.lowercase()
        return lower.contains(".paytm.") || lower.contains(".phonepe.") ||
                lower.contains(".gpay") || lower.contains(".bhim.")
    }

    fun isBlockedAction(label: String): Boolean {
        val lower = label.lowercase()
        return lower.contains("upi pin") || lower.contains("enter pin") ||
                lower.contains("cvv") || lower.contains("card number") ||
                lower.contains("bank account password")
    }

    const val BLOCKED_MESSAGE = "Paise ya UPI wala kaam main nahi karta, ye aap khud karein."
}
