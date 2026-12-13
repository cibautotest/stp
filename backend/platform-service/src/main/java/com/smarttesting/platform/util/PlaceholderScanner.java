package com.smarttesting.platform.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 占位符扫描器（平台侧）。语法与规则见 openspec/changes/nested-variable-paths/design.md D3：
 * - 占位符 ${路径}，路径形如 贷款[1].主贷人.姓名（key 规则见 {@link VariablePath}）；
 * - $${路径} 为转义（输出字面量 ${路径}，不参与解析）；
 * - 宽松识别：凡 ${...}（内容 1~500 字符、不含 } 与换行）都抓出来，再交给路径校验判定三态。
 * 引擎侧对应实现：execute-service/src/core/placeholder.ts，两边测试用例逐条对应。
 */
public final class PlaceholderScanner {

    /** 第一组为转义，第二组为占位符；内容上限 500（超长内容按普通文本处理，200 以内的非法路径由 VariablePath 报原因） */
    public static final Pattern PLACEHOLDER =
            Pattern.compile("\\$\\$\\{([^}\\n]{1,500})\\}|\\$\\{([^}\\n]{1,500})\\}");

    public enum TokenType { TEXT, ESCAPE, PLACEHOLDER }

    public static final class Token {
        private final TokenType type;
        private final String text;
        private final String name;

        Token(TokenType type, String text, String name) {
            this.type = type;
            this.text = text;
            this.name = name;
        }

        public TokenType getType() { return type; }

        /** 原文片段（转义 token 为 "$${...}"，占位符 token 为 "${...}"） */
        public String getText() { return text; }

        /** 占位符 / 转义 token 的路径；文本 token 为 null */
        public String getName() { return name; }
    }

    private PlaceholderScanner() {
    }

    /** 文本中未转义的占位符路径，去重并保持首次出现顺序 */
    public static List<String> names(String text) {
        if (text == null || text.isEmpty()) return new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            if (m.group(2) != null) names.add(m.group(2));
        }
        return new ArrayList<>(names);
    }

    /**
     * 去掉整行注释（以 // 开头的行），用于扫描录制脚本：脚本头部的说明文字里会出现 "${name}" 这样的示例写法，
     * 它们不是用例引用的参数。只处理整行注释，行尾注释与字符串里的 "//"（如网址）原样保留。
     */
    public static String stripLineComments(String text) {
        if (text == null || text.isEmpty()) return "";
        return text.replaceAll("(?m)^[ \\t]*//[^\\n]*", "");
    }

    /** 文本是否含未转义的有效占位符 */
    public static boolean containsPlaceholder(String text) {
        if (text == null || text.isEmpty()) return false;
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            if (m.group(2) != null) return true;
        }
        return false;
    }

    /** 多个文本中任一含占位符 */
    public static boolean containsAnyPlaceholder(String... texts) {
        if (texts == null) return false;
        for (String t : texts) {
            if (containsPlaceholder(t)) return true;
        }
        return false;
    }

    /** 把文本切成 文本 / 转义 / 占位符 三类 token（顺序拼接等于原文） */
    public static List<Token> tokenize(String text) {
        List<Token> tokens = new ArrayList<>();
        if (text == null || text.isEmpty()) return tokens;
        Matcher m = PLACEHOLDER.matcher(text);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) tokens.add(new Token(TokenType.TEXT, text.substring(last, m.start()), null));
            if (m.group(1) != null) {
                tokens.add(new Token(TokenType.ESCAPE, m.group(), m.group(1)));
            } else {
                tokens.add(new Token(TokenType.PLACEHOLDER, m.group(), m.group(2)));
            }
            last = m.end();
        }
        if (last < text.length()) tokens.add(new Token(TokenType.TEXT, text.substring(last), null));
        return tokens;
    }
}
