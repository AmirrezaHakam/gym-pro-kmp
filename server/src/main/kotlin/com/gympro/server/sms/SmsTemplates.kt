package com.gympro.server.sms

object SmsTemplates {
    fun welcome(memberName: String, memberCode: String): String =
        "$memberName عزیز، به باشگاه جیم‌پرو خوش آمدید! کد عضویت شما: $memberCode"

    fun paymentReceipt(memberName: String, amountToman: Long, description: String): String =
        "$memberName عزیز، پرداخت $amountToman تومان بابت «$description» با موفقیت ثبت شد. باشگاه جیم‌پرو"

    fun expiryReminder(memberName: String, daysUntilExpiry: Int? = null): String = when {
        daysUntilExpiry == null ->
            "$memberName عزیز، اشتراک باشگاه شما رو به پایان است. برای تمدید بدون وقفه به پذیرش مراجعه کنید. باشگاه جیم‌پرو"
        daysUntilExpiry <= 0 ->
            "$memberName عزیز، اعتبار اشتراک باشگاه شما امروز به پایان می‌رسد. جهت تمدید با پذیرش هماهنگ کنید. باشگاه جیم‌پرو"
        else ->
            "$memberName عزیز، تنها $daysUntilExpiry روز تا پایان اشتراک شما باقی مانده است. جهت تمدید اقدام نمایید. باشگاه جیم‌پرو"
    }

    fun inactiveReminder(memberName: String, daysSinceLastCheckIn: Int): String =
        "$memberName عزیز، $daysSinceLastCheckIn روز است در باشگاه حضور نداشته‌اید؛ منتظر دیدار مجدد شما در تمرین هستیم! باشگاه جیم‌پرو"

    fun debtSettlement(memberName: String, settledAmountToman: Long, remainingDebtToman: Long): String =
        "$memberName عزیز، تسویه بدهی به مبلغ $settledAmountToman تومان ثبت شد. مانده بدهی: $remainingDebtToman تومان. باشگاه جیم‌پرو"
}
