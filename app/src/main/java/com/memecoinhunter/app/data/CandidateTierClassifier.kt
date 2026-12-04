package com.memecoinhunter.app.data

enum class CandidateTier(val title: String, val explanation: String) {
    REVIEW("سطح ۱ — قابل بررسی", "امتیاز بازار مناسب است و بررسی پایه امنیتی انجام شده؛ این سطح تضمین امنیت یا مجوز خرید نیست."),
    CAUTION("سطح ۲ — نیازمند احتیاط", "داده‌ها یا بررسی امنیتی ناقص‌اند؛ بررسی دستی لازم است."),
    HIGH_RISK("سطح ۳ — پرریسک / ردشده", "امتیاز یا داده‌ها ضعیف‌اند، یا هشدار امنیتی مهمی گزارش شده است.")
}

object CandidateTierClassifier {

    fun classify(
        score: Int?,
        completeness: Int,
        security: TokenSecurityAssessment? = null
    ): CandidateTier {
        if (score == null || completeness < 60 || score < 45) return CandidateTier.HIGH_RISK

        // A market score alone must never promote a token when security data
        // has not yet been fetched or is unavailable.
        if (security == null) return CandidateTier.CAUTION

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

        // Transfer extensions require manual inspection, not an automatic
        // high-risk verdict.
        if (security.transferFeePresent == true || security.transferHookPresent == true) {
            return CandidateTier.CAUTION
        }

        if (security.status != "PARTIAL CHECK ONLY — BUY BLOCKED") {
            return CandidateTier.CAUTION
        }

        return when {
            score >= 70 && completeness >= 80 -> CandidateTier.REVIEW
            score >= 45 -> CandidateTier.CAUTION
            else -> CandidateTier.HIGH_RISK
        }
    }
}
