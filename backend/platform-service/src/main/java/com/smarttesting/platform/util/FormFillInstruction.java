package com.smarttesting.platform.util;

import com.smarttesting.platform.model.NlpOptimizeResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 表单批量填写步骤描述的解析与格式化。
 *
 * 语法（与执行引擎 execute-service/src/core/form-fill.ts 的 parseFormFillInstruction / formatFormFillInstruction 一致）：
 *   批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]；取消勾选[通知]；单选[性别]=男
 * 落库的是这一行文本（执行引擎按同一套语法识别），结构化动作（actions）由程序从文本解析，不依赖模型另行输出。
 */
public final class FormFillInstruction {

    public static final String PREFIX = "批量填写";

    /** 「批量填写：…」行，前面允许带程序加的【动态】/[动态] 标记 */
    private static final Pattern PREFIX_PATTERN = Pattern.compile(
            "^(\\s*(?:[\\[【]动态[\\]】]\\s*)?)" + PREFIX + "\\s*[：:]");
    private static final Pattern ACTION_PATTERN = Pattern.compile("^(输入|选择|勾选|取消勾选|单选)\\[(.+?)\\](?:=(.*))?$");
    /** 取值里又出现"动作[字段]"：多半是逗号分隔的多个字段被写进了同一个取值 */
    private static final Pattern ACTION_IN_VALUE_PATTERN = Pattern.compile("(输入|选择|勾选|取消勾选|单选)\\[");
    /** 宽松解析：前缀（动态标记、「批量填写：」）都可缺省 */
    private static final Pattern LENIENT_HEAD_PATTERN = Pattern.compile(
            "^\\s*(?:[\\[【]动态[\\]】]\\s*)?(?:" + PREFIX + "\\s*[：:]\\s*)?");
    /** 宽松解析：字段名两侧的括号可缺省，等号支持全角 */
    private static final Pattern LENIENT_ACTION_PATTERN = Pattern.compile(
            "^(输入|选择|勾选|取消勾选|单选)\\s*([\\[【])?\\s*(.+?)\\s*([\\]】])?\\s*(?:[=＝]\\s*(.*))?$");
    /** 不带方括号的字段名里不该出现的动作词 */
    private static final Pattern BARE_FIELD_ACTION_PATTERN = Pattern.compile("点击|输入|选择|勾选|单选|提交|保存|滚动|悬停|按下");
    /**
     * 字段名结尾的界面名词：「用例编号输入框」「测试指令（NLP）输入框」这类叫法里的「输入」是名词的一部分，
     * 不能当成"把后面的动作写进了字段名"。判动作词前先剥掉这层后缀。
     */
    private static final Pattern UI_NOUN_SUFFIX = Pattern.compile("(输入框|输入栏|文本框|文本域|选择框|下拉框|输入区域|输入项|控件|区域|框)$");
    /** 没有方括号时，取值里又冒出「动作 + 等号」= 分隔符丢了、多个字段被塞进同一个取值，不替模型切分 */
    private static final Pattern EMBEDDED_ACTION_VALUE = Pattern.compile("(?:输入|选择|单选|勾选|取消勾选)\\s*[^=＝；;，,\\s]{1,20}[=＝]");
    private static final Map<String, String> TYPE_OF_WORD = new LinkedHashMap<>();
    private static final Map<String, String> WORD_OF_TYPE = new LinkedHashMap<>();

    static {
        TYPE_OF_WORD.put("输入", "input");
        TYPE_OF_WORD.put("选择", "select");
        TYPE_OF_WORD.put("勾选", "check");
        TYPE_OF_WORD.put("取消勾选", "uncheck");
        TYPE_OF_WORD.put("单选", "radio");
        for (Map.Entry<String, String> e : TYPE_OF_WORD.entrySet()) {
            WORD_OF_TYPE.put(e.getValue(), e.getKey());
        }
    }

    private FormFillInstruction() {
    }

    /** 这一行是不是「批量填写：…」步骤描述 */
    public static boolean isFormFill(String line) {
        return line != null && PREFIX_PATTERN.matcher(line).find();
    }

    /** 「批量填写：输入[姓名]=张三；勾选[协议]」→ 动作列表；格式不对时抛 IllegalArgumentException 并指出是哪一段 */
    public static List<NlpOptimizeResult.FormFillAction> parse(String line) {
        Matcher head = PREFIX_PATTERN.matcher(line);
        if (!head.find()) {
            throw new IllegalArgumentException("不是批量填写步骤：" + line);
        }
        String body = line.substring(head.end());
        List<NlpOptimizeResult.FormFillAction> actions = new ArrayList<>();
        for (String part : body.split("[；;]")) {
            String text = part.trim();
            if (text.isEmpty()) continue;
            Matcher m = ACTION_PATTERN.matcher(text);
            if (!m.matches()) {
                throw new IllegalArgumentException("批量填写步骤无法识别：" + text
                        + "（应形如 输入[字段]=值 / 选择[字段]=值 / 勾选[字段] / 单选[字段]=值）");
            }
            NlpOptimizeResult.FormFillAction action = new NlpOptimizeResult.FormFillAction();
            action.setType(TYPE_OF_WORD.get(m.group(1)));
            action.setField(m.group(2).trim());
            action.setValue(m.group(3) == null ? "" : m.group(3).trim());
            // 逗号分隔的多个字段会被当成前一个字段的取值原样填进页面：判为不合规
            if (ACTION_IN_VALUE_PATTERN.matcher(action.getValue()).find()) {
                throw new IllegalArgumentException("批量填写步骤里\"" + action.getField() + "\"的取值中出现了另一个动作：\""
                        + action.getValue() + "\"（多个字段请用「；」分隔）");
            }
            actions.add(action);
        }
        if (actions.isEmpty()) {
            throw new IllegalArgumentException("批量填写步骤为空：" + line);
        }
        return actions;
    }

    /**
     * 宽松解析：模型给出的 formFill 指令写法不标准时（漏方括号、中文逗号分隔、全角括号 / 等号），
     * 尽量还原出动作列表，调用方再用 {@link #format} 写成标准格式。还原不了返回 null。
     */
    public static List<NlpOptimizeResult.FormFillAction> normalizeLenient(String line) {
        if (line == null) return null;
        String text = line.trim();
        Matcher head = LENIENT_HEAD_PATTERN.matcher(text);
        if (head.find()) text = text.substring(head.end());
        if (text.isEmpty()) return null;
        // 分号分隔；逗号只有后面紧跟另一个"字段=值"（勾选类可以不带值）时才算分隔，取值里的逗号不动
        String[] parts = text.split("[；;]|[，,](?=(?:(?:输入|选择|单选)[^，,；;]*?[=＝]|(?:勾选|取消勾选)[^，,；;]*?$))");
        List<NlpOptimizeResult.FormFillAction> actions = new ArrayList<>();
        for (String part : parts) {
            Matcher m = LENIENT_ACTION_PATTERN.matcher(part.trim());
            if (!m.matches()) return null;
            NlpOptimizeResult.FormFillAction action = new NlpOptimizeResult.FormFillAction();
            action.setType(TYPE_OF_WORD.get(m.group(1)));
            action.setField(m.group(3).trim());
            action.setValue(m.group(5) == null ? "" : m.group(5).trim());
            // 括号要成对出现才算写了方括号
            boolean hadBrackets = m.group(2) != null && m.group(4) != null;
            // 没有方括号时必须能分清字段和取值：输入 / 选择 / 单选要带等号，否则整行当成了字段名，不替模型猜
            if (action.getField().isEmpty() || (m.group(5) == null && requiresValue(action.getType()))) return null;
            // 没有方括号时字段名没有边界：剥掉「输入框 / 下拉框」这类界面名词后仍出现动作词，才算把后面的操作写了进来
            if (!hadBrackets) {
                String bareField = UI_NOUN_SUFFIX.matcher(action.getField()).replaceAll("");
                if (BARE_FIELD_ACTION_PATTERN.matcher(bareField).find()) return null;
                if (EMBEDDED_ACTION_VALUE.matcher(action.getValue()).find()) return null;
            }
            actions.add(action);
        }
        return actions.isEmpty() ? null : actions;
    }

    private static boolean requiresValue(String type) {
        return !"check".equals(type) && !"uncheck".equals(type);
    }

    /** 动作列表 → 步骤描述（与 parse 互逆） */
    public static String format(List<NlpOptimizeResult.FormFillAction> actions) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (NlpOptimizeResult.FormFillAction action : actions) {
            if (!first) sb.append('；');
            first = false;
            sb.append(WORD_OF_TYPE.getOrDefault(action.getType(), "输入")).append('[').append(action.getField()).append(']');
            if (action.getValue() != null && !action.getValue().isEmpty()) sb.append('=').append(action.getValue());
        }
        return sb.length() == 0 ? PREFIX + "：" : PREFIX + "：" + sb;
    }
}
