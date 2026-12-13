package com.smarttesting.platform.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class UploadInstructionTest {

    @Test
    @DisplayName("已是标准格式：原样返回")
    void alreadyStandard() {
        assertEquals("上传文件 C:\\test\\demo.pdf 到上传按钮", UploadInstruction.normalize("上传文件 C:\\test\\demo.pdf 到上传按钮"));
        assertEquals("上传文件 ${uploadFile} 到附件控件", UploadInstruction.normalize("上传文件 ${uploadFile} 到附件控件"));
    }

    @Test
    @DisplayName("非标准写法：改写为「上传文件 <路径> 到<控件>」")
    void rewritesNonStandard() {
        assertEquals("上传文件 C:\\test\\demo.pdf 到上传按钮", UploadInstruction.normalize("选择文件 C:\\test\\demo.pdf 并点击上传按钮"));
        assertEquals("上传文件 ./data/合同.pdf 到附件上传区域", UploadInstruction.normalize("在附件上传区域上传 ./data/合同.pdf"));
        assertEquals("上传文件 D:\\files\\a.xlsx 到上传控件", UploadInstruction.normalize("上传 D:\\files\\a.xlsx"));
        assertEquals("上传文件 ${filePath} 到上传按钮", UploadInstruction.normalize("点击上传按钮并选择文件 ${filePath}"));
    }

    @Test
    @DisplayName("动态标记保留在行首")
    void keepsDynamicPrefix() {
        assertEquals("【动态】上传文件 C:\\tmp\\shot.png 到截图上传框", UploadInstruction.normalize("【动态】把截图 C:\\tmp\\shot.png 上传到截图上传框"));
    }

    @Test
    @DisplayName("不是上传步骤 / 找不到文件路径 / 路径不唯一：不改写")
    void leavesAlone() {
        assertNull(UploadInstruction.normalize("断言文件上传成功"));
        assertNull(UploadInstruction.normalize("点击上传按钮"));
        assertNull(UploadInstruction.normalize("上传文件"));
        assertNull(UploadInstruction.normalize("比较 A:\\a.pdf 与 B:\\b.pdf 的上传结果"));
        assertNull(UploadInstruction.normalize("打开 https://example.com/report.pdf 页面"));
        assertNull(UploadInstruction.normalize(null));
    }

    @Test
    @DisplayName("isUploadIntent：有上传动作且有文件路径")
    void uploadIntent() {
        assertEquals(true, UploadInstruction.isUploadIntent("把 C:\\a.pdf 上传到附件"));
        assertEquals(false, UploadInstruction.isUploadIntent("上传文件 C:\\a.pdf 到按钮".replace("C:\\a.pdf", "")));
    }
}
