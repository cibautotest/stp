package com.smarttesting.platform.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文件上传步骤的标准写法：{@code 上传文件 <完整路径> 到<上传控件描述>}。
 * 执行引擎按这个写法预注册文件选择框；用户或模型写得不标准（"选择文件 X 并点击上传按钮"）时由这里改写。
 * 只在"有上传动作 + 能唯一确定一个文件路径"时改写，其余一律不动。
 */
public final class UploadInstruction {

    private UploadInstruction() {
    }

    /** 文件路径：盘符绝对路径、UNC 路径、以 ./ ../ ~ / 开头或含目录分隔符的相对路径、${占位符}；或带常见扩展名的裸文件名 */
    private static final Pattern PATH = Pattern.compile(
            "(?<![\\w$])(?:[A-Za-z]:[\\\\/][^\\s，。；,;\"'<>|*?]+|\\\\\\\\[^\\s，。；,;\"'<>|*?]+"
                    + "|(?:\\./|\\.\\./|~/|/)[^\\s，。；,;\"'<>|*?]+"
                    + "|[\\w\\u4e00-\\u9fa5$\\{\\}-]+[\\\\/][\\w\\u4e00-\\u9fa5$\\{\\}.\\\\/-]+"
                    + "|\\$\\{[^}]+\\}"
                    + "|[\\w\\u4e00-\\u9fa5$\\{\\}-]+\\.[A-Za-z][A-Za-z0-9]{0,7}(?![\\w/]))");

    /** 裸文件名（不含目录）只认常见文档 / 图片 / 压缩包扩展名，避免把句末英文单词当成文件 */
    private static final Pattern BARE_NAME_EXT = Pattern.compile(
            "\\.(pdf|docx?|xlsx?|pptx?|csv|txt|png|jpe?g|gif|bmp|zip|rar|7z|json|xml|yaml|yml)$", Pattern.CASE_INSENSITIVE);

    private static final Pattern UPLOAD_VERB = Pattern.compile("上传|选择文件|选择本地文件|附件");
    private static final Pattern DYNAMIC_PREFIX = Pattern.compile("^\\s*[\\[【]动态[\\]】]\\s*");
    /** 控件描述里要去掉的动作词与连接词（"按钮 / 控件 / 区域 / 框"是控件名的一部分，保留） */
    private static final Pattern LEADING_NOISE = Pattern.compile(
            "^(?:(?:请|然后|再|接着|并|且|在|把|将|点击|选择文件|选择|本地|到|至)"
                    + "|(?:上传|文件|附件)(?!(?:按钮|控件|区域|区|框|图标|入口|上传)))+");
    private static final Pattern TRAILING_NOISE = Pattern.compile("(?:并|然后|再|接着|点击|选择文件|选择|上传|文件|附件|进行|即可|完成|到|至)+$");
    private static final Pattern MIDDLE_NOISE = Pattern.compile("(?:并|并且|然后|接着|再|之后|随后)(?:点击|选择文件|选择|上传|进行)?");

    /** 是否像一条上传步骤：有上传动作，且能找到文件路径 */
    public static boolean isUploadIntent(String line) {
        return line != null && UPLOAD_VERB.matcher(line).find() && !paths(line).isEmpty();
    }

    /**
     * 改写为标准写法；已是标准写法原样返回；不是上传步骤或无法唯一确定路径时返回 null（保持原文）。
     */
    public static String normalize(String line) {
        if (line == null) return null;
        String body = line.trim();
        Matcher dynamic = DYNAMIC_PREFIX.matcher(body);
        String prefix = "";
        if (dynamic.find()) {
            prefix = dynamic.group();
            body = body.substring(dynamic.end()).trim();
        }
        if (body.startsWith("上传文件 ")) return line;
        java.util.List<int[]> paths = paths(body);
        // 路径必须唯一：出现两个及以上文件路径时不替用户决定传哪一个
        if (!UPLOAD_VERB.matcher(body).find() || paths.size() != 1) return null;
        int[] p = paths.get(0);
        String path = body.substring(p[0], p[1]).replaceAll("^[\"'“”‘’]|[\"'“”‘’]", "");
        // 控件描述：优先取路径后面的文字（"… 到上传按钮"），没有再取路径前面的（"在附件区域上传 …"）
        String control = clean(body.substring(p[1]));
        if (control.isEmpty()) control = clean(body.substring(0, p[0]));
        if (control.isEmpty()) control = "上传控件";
        return prefix + "上传文件 " + path + " 到" + control;
    }

    /** 去掉标点、动作词与连接词，留下控件名称 */
    private static String clean(String raw) {
        String s = raw.replaceAll("[，。；,;：:！!\"'“”‘’]", " ").trim();
        for (int i = 0; i < 6; i++) {
            String next = LEADING_NOISE.matcher(s).replaceFirst("");
            next = TRAILING_NOISE.matcher(next).replaceFirst("");
            next = MIDDLE_NOISE.matcher(next).replaceAll(" ");
            next = LEADING_NOISE.matcher(next).replaceFirst("");
            next = next.replaceAll("\\s+", " ").trim();
            if (next.equals(s)) break;
            s = next;
        }
        return s.trim();
    }

    /** 文本中所有文件路径的区间（互不包含） */
    private static java.util.List<int[]> paths(String text) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        Matcher m = PATH.matcher(text);
        while (m.find()) {
            String hit = m.group();
            // 盘符 / UNC / 目录分隔符 / 占位符形式直接认可；裸文件名要求是常见文档扩展名
            boolean shaped = hit.contains("\\") || hit.contains("/") || hit.startsWith("${") || BARE_NAME_EXT.matcher(hit).find();
            if (!shaped) continue;
            boolean covered = false;
            for (int[] o : out) {
                if (m.start() >= o[0] && m.end() <= o[1]) { covered = true; break; }
            }
            if (!covered) out.add(new int[]{m.start(), m.end()});
        }
        return out;
    }
}
