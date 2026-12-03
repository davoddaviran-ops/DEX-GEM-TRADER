package com.memecoinhunter.app.data

enum class CandidateTier(val title: String, val explanation: String) {
    REVIEW("سطح ۱ — قابل بررسی", "امتیاز و کامل بودن داده‌های بازار مناسب است؛ امنیت توکن تأیید نشده است."),
    CAUTION("سطح ۲ — نیازمند احتیاط", "داده‌ها یا بررسی امنیتی ناقص‌اند؛ بررسی دستی لازم است."),
    HIGH_RISK("سطح ۳ — پرریسک / ردشده", "امتیاز یا داده‌ها ضعیف‌اند، یا هشدار امنیتی مهمی گزارش شده است.")
}

object CandidateTierClassifier {

    fun classify(
        score: Int?,
        completeness: Int,
        security: TokenSecurityAssessment? = null
    ): CandidateTier {
        if (score == null || completeness < 60) return CandidateTier.HIGH_RISK

        if (security != null) {
            val concentrationRisk =
                (security.topHolderPercent ?: 0.0) >= 20.0 ||
                (security.topTenHolderPercent ?: 0.0) >= 50.0
            val authorityRisk =
                security.mintable == true ||
                security.freezable == true ||
                security.closable == true ||
                security.nonTransferable == true ||
                security.defaultAccountState == "2" ||
                security.balanceMutable == true

            if (concentrationRisk || authorityRisk) return CandidateTier.HIGH_RISK

            // These extensions can alter transfer behavior or impose fees.
            // Their presence requires manual inspection, not a high-risk verdict.
            val transferExtensionNeedsReview =
                security.transferFeePresent == true ||
                security.transferHookPresent == true
            if (transferExtensionNeedsReview) return CandidateTier.CAUTION

            if (security.status != "PARTIAL CHECK ONLY — BUY BLOCKED") {
                return CandidateTier.CAUTION
            }
        }

        return when {
            score >= 70 && completeness >= 80 -> CandidateTier.REVIEW
            score >= 45 -> CandidateTier.CAUTION
            else -> CandidateTier.HIGH_RISK
        }
    }
}
