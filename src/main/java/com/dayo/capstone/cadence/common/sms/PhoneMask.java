package com.dayo.capstone.cadence.common.sms;

/** For logs: keeps the last three digits only, e.g. "+234******123". */
public final class PhoneMask {

    private PhoneMask() {}

    public static String mask(String phone) {
        if (phone == null || phone.isBlank()) return "(none)";
        String p = phone.trim();
        if (p.length() <= 3) return "***";
        String prefix = p.startsWith("+") && p.length() > 7 ? p.substring(0, 4) : "";
        return prefix + "*".repeat(p.length() - prefix.length() - 3) + p.substring(p.length() - 3);
    }
}
