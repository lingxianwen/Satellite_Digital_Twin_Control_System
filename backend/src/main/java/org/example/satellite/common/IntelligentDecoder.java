package org.example.satellite.common;

import org.example.satellite.telemetry.pojo.TelemetryParamDef;
import org.example.satellite.telemetry.server.InfluxDBService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 智能遥测解码器。
 *
 * <p>处理流程：</p>
 * <ol>
 *     <li>识别可能存在的 2 字节外层长度字段；</li>
 *     <li>从 APID 起点向 TelemetryParserUtils 传入数据；</li>
 *     <li>依据 telemetry_param_def 读取原始码值；</li>
 *     <li>依据 raw_formula / data_type 转换工程值；</li>
 *     <li>同时返回旧扁平结构与前端表格所需的 _PARAMS 详细结构。</li>
 * </ol>
 */
@Service
public class IntelligentDecoder {

    @Autowired(required = false)
    private InfluxDBService influxService;

    /**
     * 处理单行连续 HEX 数据包。
     *
     * @param hexLine 示例：00FA01B0C53900F303...
     * @return 解码后的字段；无法识别或非法时返回 null
     */
    public Map<String, Object> processHexPacket(String hexLine) {
        if (hexLine == null) {
            return null;
        }
        String cleanHex = hexLine.trim().toUpperCase(Locale.ROOT);
        if (cleanHex.length() < 12 || (cleanHex.length() & 1) != 0) {
            System.err.println("HEX 长度非法: " + cleanHex.length());
            return null;
        }
        if (!cleanHex.matches("^[0-9A-F]+$")) {
            System.err.println("HEX 内容非法，请传入不带空格的连续 HEX 字符串");
            return null;
        }

        try {
            int frameBaseHexIndex = detectFrameBaseHexIndex(cleanHex);
            if (cleanHex.length() < frameBaseHexIndex + 4) {
                return null;
            }

            String apid = cleanHex.substring(frameBaseHexIndex, frameBaseHexIndex + 4);
            String telemetryHex = cleanHex.substring(frameBaseHexIndex);
            List<TelemetryParamDef> definitions = DictionaryManager.getParamsByApid(apid);
            if (definitions == null || definitions.isEmpty()) {
                System.out.println("未知 APID: " + apid);
                return null;
            }

            Map<String, Object> fields = new LinkedHashMap<>();
            Map<String, Object> paramDetails = new LinkedHashMap<>();
            TelemetryParamDef metaDef = definitions.get(0);

            for (TelemetryParamDef def : definitions) {
                try {
                    boolean bitOffsetField = shouldUseBitOffset(def, definitions);
                    Object rawValue = TelemetryParserUtils.parse(telemetryHex, def, bitOffsetField);
                    Object engineeringValue = bitOffsetField ? rawValue : convertToEngineeringValue(rawValue, def);
                    if (engineeringValue == null) {
                        continue;
                    }

                    String paramCode = def.getParamCode();
                    fields.put(paramCode, engineeringValue);

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("paramCode", paramCode);
                    item.put("paramName", def.getParamName());
                    item.put("rawValue", rawValue);
                    item.put("value", engineeringValue);
                    item.put("unit", getUnitSafely(def));
                    item.put("byteOffset", def.getByteOffset());
                    item.put("bitOffset", def.getBitOffset());
                    item.put("dataType", def.getDataType());
                    item.put("formula", getRawFormulaSafely(def));
                    paramDetails.put(paramCode, item);

                    if ("TMEZD01157".equals(paramCode)
                            || "TMEZD01158".equals(paramCode)
                            || "TMEZD01247".equals(paramCode)) {
                        System.out.println(paramCode + " raw=" + rawValue
                                + ", value=" + engineeringValue + " " + getUnitSafely(def));
                    }
                } catch (Exception paramError) {
                    System.err.println("参数 " + def.getParamCode() + " 解析异常: "
                            + paramError.getMessage());
                }
            }

            /*
             * 需要落库时恢复下段代码：
             * Map<String, String> tags = new HashMap<>();
             * tags.put("apid", apid);
             * tags.put("sat_model", defaultString(metaDef.getSatModel(), "UNKNOWN"));
             * tags.put("subsystem", defaultString(metaDef.getSubsystem(), "UNKNOWN"));
             * influxService.writeTelemetry("parsed_telemetry", tags, fields);
             */

            Map<String, Object> result = new LinkedHashMap<>(fields);
            result.put("_APID", apid);
            result.put("_SAT_MODEL", defaultString(metaDef.getSatModel(), "UNKNOWN"));
            result.put("_SUBSYSTEM", defaultString(metaDef.getSubsystem(), "UNKNOWN"));
            result.put("_FRAME_BASE_HEX_INDEX", frameBaseHexIndex);
            result.put("_PARAMS", paramDetails);
            return result;
        } catch (Exception ex) {
            System.err.println("解码器处理失败: " + ex.getMessage());
            ex.printStackTrace();
            return null;
        }
    }

    /**
     * 将 rawValue 转换为工程值。
     */
    private Object convertToEngineeringValue(Object rawValue, TelemetryParamDef def) {
        if (rawValue == null) {
            return null;
        }

        String type = safeLower(def.getDataType());
        String formula = getRawFormulaSafely(def);

        // 位/位域已经由 TelemetryParserUtils 返回真正的 0/1 或字段值，禁止再次换算。
        if (isBitType(type)) {
            return rawValue;
        }

        if (!(rawValue instanceof Number)) {
            return rawValue;
        }
        Number rawNumber = (Number) rawValue;

        // DateTimeS 的原 C# 算法以 2017-01-01 为历元；无论原表公式是否更新均正确处理。
        if ("datetimes".equals(type)) {
            return EngineeringValueConverter.computeUtcBy2017(rawNumber.longValue());
        }

        // EHV4 等复杂函数：数据库只保存函数标识，算法由 Java 执行。
        if (EngineeringValueConverter.supports(formula)) {
            return EngineeringValueConverter.convert(formula, rawNumber);
        }

        // SQL 中尚存在 EHV5/EHV7/EHV8 标识，但当前提供的文件只给出了 EHV4 实现。
        if (formula != null && formula.trim().matches("(?i)^EHV\\d+$")) {
            System.err.println("参数 " + def.getParamCode() + " 的规则 " + formula
                    + " 尚未提供原算法，当前保留原始码值");
            return rawValue;
        }

        double x = rawNumber.doubleValue();
        if (formula != null && !formula.trim().isEmpty()) {
            String expression = formula.trim()
                    .replace(" ", "")
                    .replaceFirst("(?i)^Y=", "")
                    .replace('x', 'X');
            if (expression.contains("X")) {
                return new ExpressionParser(expression, x).parse();
            }
        }

        Double coefficient = toDouble(def.getCoefficient());
        Double intercept = toDouble(def.getIntercept());
        if (coefficient != null) {
            return x * coefficient + (intercept == null ? 0.0D : intercept);
        }
        return rawValue;
    }

    /**
     * 输入可能为“长度字段 + APID + 数据”或“APID + 数据”。
     * 返回值单位为 HEX 字符下标。
     */
    private int detectFrameBaseHexIndex(String cleanHex) {
        if (cleanHex.length() >= 8) {
            int totalBytes = cleanHex.length() / 2;
            int firstWord = Integer.parseInt(cleanHex.substring(0, 4), 16);
            if (firstWord == totalBytes - 2) {
                return 4;
            }
        }
        return 0;
    }

    private boolean isBitType(String type) {
        return "bit".equals(type)
                || "bool".equals(type)
                || "boolean".equals(type)
                || type.matches("bits[1-8]");
    }

    private boolean shouldUseBitOffset(TelemetryParamDef def, List<TelemetryParamDef> definitions) {
        String type = safeLower(def.getDataType());
        if (isBitType(type)) {
            return true;
        }

        Integer byteOffset = def.getByteOffset();
        Integer bitOffset = def.getBitOffset();
        Integer dataLen = def.getDataLen();
        if (byteOffset == null || bitOffset == null || dataLen == null || dataLen != 1) {
            return false;
        }
        if (bitOffset < 0 || bitOffset > 7) {
            return false;
        }

        for (TelemetryParamDef other : definitions) {
            if (other == def) {
                continue;
            }
            if (byteOffset.equals(other.getByteOffset())
                    && dataLen.equals(other.getDataLen())
                    && other.getBitOffset() != null
                    && !bitOffset.equals(other.getBitOffset())) {
                return true;
            }
        }

        return false;
    }

    private String safeLower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String defaultString(String value, String defaultValue) {
        return value == null || value.trim().isEmpty() ? defaultValue : value;
    }

    private String getUnitSafely(TelemetryParamDef def) {
        return def.getUnit() == null ? "" : def.getUnit().toString();
    }

    private String getRawFormulaSafely(TelemetryParamDef def) {
        return def.getRawFormula();
    }

    private Double toDouble(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        return Double.parseDouble(value.toString());
    }

    /**
     * 支持 SQL 现有的 Y=X、Y=X*0.1、Y=X*20/65535-10、含括号四则运算等公式。
     */
    private static final class ExpressionParser {
        private final String input;
        private final double x;
        private int pos;

        private ExpressionParser(String input, double x) {
            this.input = input;
            this.x = x;
        }

        private double parse() {
            double value = parseExpression();
            if (pos != input.length()) {
                throw new IllegalArgumentException("公式存在无法解析内容: " + input.substring(pos));
            }
            return value;
        }

        private double parseExpression() {
            double value = parseTerm();
            while (pos < input.length()) {
                char op = input.charAt(pos);
                if (op != '+' && op != '-') {
                    break;
                }
                pos++;
                double right = parseTerm();
                value = op == '+' ? value + right : value - right;
            }
            return value;
        }

        private double parseTerm() {
            double value = parseFactor();
            while (pos < input.length()) {
                char op = input.charAt(pos);
                if (op != '*' && op != '/') {
                    break;
                }
                pos++;
                double right = parseFactor();
                value = op == '*' ? value * right : value / right;
            }
            return value;
        }

        private double parseFactor() {
            if (pos >= input.length()) {
                throw new IllegalArgumentException("公式缺少数值: " + input);
            }
            char c = input.charAt(pos);
            if (c == '+') {
                pos++;
                return parseFactor();
            }
            if (c == '-') {
                pos++;
                return -parseFactor();
            }
            if (c == '(') {
                pos++;
                double value = parseExpression();
                if (pos >= input.length() || input.charAt(pos) != ')') {
                    throw new IllegalArgumentException("公式括号不匹配: " + input);
                }
                pos++;
                return value;
            }
            if (c == 'X') {
                pos++;
                return x;
            }
            return parseNumber();
        }

        private double parseNumber() {
            int begin = pos;
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (Character.isDigit(c) || c == '.') {
                    pos++;
                    continue;
                }
                if ((c == 'E' || c == 'e') && pos + 1 < input.length()) {
                    pos++;
                    if (pos < input.length()
                            && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                        pos++;
                    }
                    continue;
                }
                break;
            }
            if (begin == pos) {
                throw new IllegalArgumentException("公式数字格式非法，位置 " + pos + ": " + input);
            }
            return Double.parseDouble(input.substring(begin, pos));
        }
    }
}
