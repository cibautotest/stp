/**
 * 步骤状态判定（纯逻辑，浏览器与 Node 单测共用）。
 * 规则：只要步骤文本或它在对话区的响应里出现 Task failed，这条步骤就是失败的，
 * 不依赖录制时靠页面变化推断出的状态（那种推断有时会把失败判成成功）。
 */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api;
  if (root) root.MidsceneStepStatus = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this), function () {
  'use strict';

  var FAILED_MARKER = /task[\s_]*failed/i;

  /** 文本里是否含失败标记 Task failed */
  function hasFailedMarker(text) {
    return FAILED_MARKER.test(String(text == null ? '' : text));
  }

  /** 压缩空白并去掉首尾空格，用于把步骤文本和用户气泡文本对上 */
  function normalizeStepText(text) {
    return String(text == null ? '' : text).replace(/\s+/g, ' ').trim();
  }

  /**
   * 纠正步骤状态：步骤文本含失败标记，或对话区里同一文本的用户气泡之后出现了失败标记，都改为 failure。
   * failedBubbleTexts：对话区里响应含失败标记的气泡文本列表；同文本步骤出现多次时，一条失败文本只纠正一条。
   * 不修改入参，返回新的数组。
   */
  function correctFailedSteps(steps, failedBubbleTexts) {
    var remaining = (failedBubbleTexts || []).map(normalizeStepText);
    return (steps || []).map(function (step) {
      if (step.status === 'failure') return step;
      if (hasFailedMarker(step.text)) return Object.assign({}, step, { status: 'failure' });
      var index = remaining.indexOf(normalizeStepText(step.text));
      if (index < 0) return step;
      remaining.splice(index, 1);
      return Object.assign({}, step, { status: 'failure' });
    });
  }

  return {
    hasFailedMarker: hasFailedMarker,
    normalizeStepText: normalizeStepText,
    correctFailedSteps: correctFailedSteps
  };
});
