package org.example.satellite.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * 工程值转换工具类
 *
 * 用法：
 * 1. telemetry_param_def.raw_formula 中保存规则名称，例如 EHV4、EHV51、computeUTC；
 * 2. IntelligentDecoder 解析出原始码值 rawValue；
 * 3. 调用 EngineeringValueConverter.supports(rule) 判断是否为复杂函数；
 * 4. 调用 EngineeringValueConverter.convert(rule, rawValue) 返回工程值。
 */
public final class EngineeringValueConverter {

    private static final DateTimeFormatter UTC_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'");

    private EngineeringValueConverter() {
    }

    public static boolean supports(String ruleName) {
        if (ruleName == null || ruleName.trim().isEmpty()) {
            return false;
        }

        switch (normalize(ruleName)) {
            case "EHV4":
            case "EHV51":
            case "EHV52":
            case "EHV53":
            case "EHV54":
            case "COMPUTEUTC":
            case "COMPUTECUCBY2017":
            case "COMPUTEBARCURR":
            case "COMPUTETEMP":
            case "COMPUTEEPSBATTTEMP":
            case "COMPUTEEPSSUNTEMP":
            case "COMPUTENTCSUNTEMP":
            case "COMPUTETEMPRANGE":
            case "COMPUTESPTXPTR":
                return true;
            default:
                return false;
        }
    }

    public static Object convert(String ruleName, Object rawValue) {
        if (ruleName == null || rawValue == null) {
            return rawValue;
        }

        if (!(rawValue instanceof Number)) {
            return rawValue;
        }

        Number value = (Number) rawValue;

        switch (normalize(ruleName)) {
            case "EHV4":
                return computeEHV4(value.longValue());
            case "EHV51":
                return computeEHV51(value.longValue());
            case "EHV52":
                return computeEHV52(value.longValue());
            case "EHV53":
                return computeEHV53(value.longValue());
            case "EHV54":
                return computeEHV54(value.longValue());
            case "COMPUTEUTC":
            case "COMPUTECUCBY2017":
                return computeUtcBy2017(value.longValue());
            case "COMPUTEBARCURR":
                return computeBarCurr(value.intValue());
            case "COMPUTETEMP":
                return computeTemp(value.intValue());
            case "COMPUTEEPSBATTTEMP":
                return computeEpsBattTemp(value.intValue());
            case "COMPUTEEPSSUNTEMP":
                return computeEpsSunTemp(value.intValue());
            case "COMPUTENTCSUNTEMP":
                return computeNtcSunTemp(value.intValue());
            case "COMPUTETEMPRANGE":
                return computeTempRange(value.intValue());
            case "COMPUTESPTXPTR":
                return computeSpTxPtr(value.intValue());
            default:
                return rawValue;
        }
    }

    private static String normalize(String ruleName) {
        return ruleName.trim()
                .replace(" ", "")
                .replace("（", "(")
                .replace("）", ")")
                .toUpperCase();
    }

    public static double computeEHV4(long raw) {
        double dVal = computeEhvResistanceFrom65535(raw);
        if (dVal <= 0.0) return 0.0;

        double a = -6.25543;
        double b = 4766.9757;
        double c = -107545.7663;

        return round(computeLogSqrtTemperature(dVal, a, b, c), 1);
    }

    public static double computeEHV51(long raw) {
        double dVal = computeEhvResistanceFrom65535(raw);
        if (dVal <= 0.0) return 0.0;

        double a = -0.01258;
        double b = 2580.0188;
        double c = -72154.2893;

        return round(computeLogSqrtTemperature(dVal, a, b, c), 1);
    }

    public static double computeEHV52(long raw) {
        double dVal = computeEhvResistanceFrom65535(raw);
        if (dVal <= 0.0) return 0.0;

        double a = -2.623;
        double b = 37.52;
        double c = -202.4;
        double d = 208.1;

        double log10R = Math.log10(dVal);
        double temperature = a * log10R * log10R * log10R
                + b * log10R * log10R
                + c * log10R
                + d;

        return round(temperature, 1);
    }

    public static double computeEHV53(long raw) {
        double dVal = computeEhvResistanceFrom65535(raw);
        if (dVal <= 0.0) return 0.0;

        double a = -2.451;
        double b = 35.53;
        double c = -194.6;
        double d = 199.2;

        double log10R = Math.log10(dVal);
        double temperature = a * log10R * log10R * log10R
                + b * log10R * log10R
                + c * log10R
                + d;

        return round(temperature, 1);
    }

    public static double computeEHV54(long raw) {
        double dVal = computeEhvResistanceFrom65535(raw);
        if (dVal <= 0.0) return 0.0;

        double a = -0.20667;
        double b = 2692.0320;
        double c = -79484.0781;

        return round(computeLogSqrtTemperature(dVal, a, b, c), 1);
    }

    /**
     * EHV4 / EHV51 / EHV52 / EHV53 / EHV54 共同前半段。
     * C#：
     * double dVal0 = (uiVal / 65535.0 * 20.0 - 10.0) * 1.0;
     * double dVal = 10000.0 * dVal0 / (5.0 - dVal0);
     */
    private static double computeEhvResistanceFrom65535(long raw) {
        double uiVal = raw & 0xFFFFL;
        double dVal0 = uiVal / 65535.0 * 20.0 - 10.0;
        double dVal = 10000.0 * dVal0 / (5.0 - dVal0);

        if (Double.isNaN(dVal) || Double.isInfinite(dVal) || dVal < 0.0) {
            return 0.0;
        }

        return dVal;
    }

    /**
     * C#：
     * double fVal = (2 * c / (-b + Math.Sqrt(b * b - 4 * c * (a - Math.Log(dVal))))) - 273.15;
     */
    private static double computeLogSqrtTemperature(double dVal, double a, double b, double c) {
        double discriminant = b * b - 4.0 * c * (a - Math.log(dVal));
        if (Double.isNaN(discriminant) || discriminant < 0.0) return 0.0;

        double denominator = -b + Math.sqrt(discriminant);
        if (Math.abs(denominator) < 1e-12) return 0.0;

        double temperature = (2.0 * c / denominator) - 273.15;
        if (Double.isNaN(temperature) || Double.isInfinite(temperature)) return 0.0;

        return temperature;
    }

    public static String computeUtcBy2017(long seconds) {
        LocalDateTime dateTime = LocalDateTime
                .of(2017, 1, 1, 0, 0, 0)
                .plusSeconds(seconds);
        return UTC_FORMATTER.format(dateTime.atOffset(ZoneOffset.UTC));
    }

    public static double computeBarCurr(int raw) {
        int uiVal = raw & 0xFF;
        double value;
        if ((uiVal & 0x80) == 0) {
            value = uiVal * 0.002;
        } else {
            value = (uiVal & 0x3F) * -0.002;
        }
        return round(value, 2);
    }

    public static double computeTemp(int raw) {
        int uiVal = raw & 0xFFFF;
        if (uiVal == 0) return 0.0;

        double dR = 3.3 * 4095.0 / uiVal - 15.0;
        if (dR <= 0.0) return 0.0;

        double dTempF = Math.log(dR / 8.2) / 3000.0 + 1.0 / 298.15;
        double value = 1.0 / dTempF - 273.15;
        return round(value, 1);
    }

    public static double computeEpsBattTemp(int raw) {
        short uiVal = (short) raw;
        double dVal = uiVal * 5.0 / 4096.0;
        double inner = 60000.0 * dVal / (16.2 - 5.0 * dVal);
        if (inner <= 0.0) return 0.0;

        double discriminant = 4622.53337 * 4622.53337
                + 4.0 * 86421.72414 * (-6.01188 - Math.log(inner));
        if (discriminant < 0.0) return 0.0;

        double value = (-86421.7 * 2.0)
                / (-4622.53337 + Math.sqrt(discriminant))
                - 273.15;
        return round(value, 1);
    }

    public static double computeEpsSunTemp(int raw) {
        short uiVal = (short) raw;
        double dVal = uiVal * 5.0 / 4096.0;
        double inner = 60000.0 * dVal / (16.2 - 5.0 * dVal);
        if (inner <= 0.0) return 0.0;

        double discriminant = 4129.16466 * 4129.16466
                + 4.0 * 100843.08151 * (-4.4532 - Math.log(inner));
        if (discriminant < 0.0) return 0.0;

        double value = (-100843.08151 * 2.0)
                / (-4129.16466 + Math.sqrt(discriminant))
                - 273.15;
        return round(value, 1);
    }

    public static double computeNtcSunTemp(int raw) {
        int uiVal = raw & 0xFFFF;
        double dVal = uiVal * 5.0 / 4096.0;
        double rCurr = 60000.0 * dVal / (16.2 - 5.0 * dVal);
        if (rCurr <= 0.0) return 0.0;

        double a1 = 0.003354016;
        double b1 = 0.0002864517;
        double c1 = 3.252255e-6;
        double d1 = 4.594501e-8;

        double rr0 = Math.log(rCurr / 10000.0);
        double value = 1.0 / (a1 + b1 * rr0 + c1 * rr0 * rr0 + d1 * rr0 * rr0 * rr0) - 273.15;
        return round(value, 1);
    }

    public static double computeTempRange(int raw) {
        int uiVal = raw & 0xFFFF;
        double dVal0 = uiVal * 10.0 / 4095.0;
        double dVal = 10000.0 * dVal0 / (5.0 - dVal0);
        if (dVal <= 0.0) return 0.0;

        double a = -2.308449;
        double b = 3776.20067;
        double c = -119566.876;
        return round(computeLogSqrtTemperature(dVal, a, b, c), 1);
    }

    public static int computeSpTxPtr(int raw) {
        return raw & 0xFFF0;
    }

    private static double round(double value, int scale) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return 0.0;
        return BigDecimal.valueOf(value)
                .setScale(scale, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
