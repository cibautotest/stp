# Spec Delta

## Purpose

执行确认框信息层级清晰：标题醒目、分区之间有间距、重规划次数有默认值可参考。

## MODIFIED Requirements

### Requirement: 定位精度说明

重规划次数输入框 SHALL 显示占位提示「默认 20」，问号提示里 SHALL 说明：默认 20 次，页面复杂或元素定位不准时可适当调高，数值越大执行越慢。

#### Scenario: 打开确认框
- **WHEN** 用户打开执行确认框
- **THEN** 重规划次数输入框显示「默认 20」，不填写时按引擎默认值执行

## ADDED Requirements

### Requirement: 确认框视觉层级

确认框标题 SHALL 明显大于正文并带一句副标题；用例与登录账户、执行方式、浏览器与定位精度、参数四个分区之间 SHALL 有间距和分隔线。

#### Scenario: 分区
- **WHEN** 用户查看确认框
- **THEN** 四个分区之间有可见的间距，标题字号大于字段标签
