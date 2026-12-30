package com.smarttesting.platform.service;

import com.smarttesting.platform.entity.TestCase;
import com.smarttesting.platform.util.CaseContentDigest;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/**
 * 用例有效内容哈希：把 steps 经 ref/group 编译期展开后计入 SHA-256。
 * 资产内容变化 → 展开内容变化 → 哈希变化 → 引用用例录制脚本 STALE（dispatched_content_hash 联动）。
 * 展开失败（循环引用/资产缺失等）时回退原始 steps 哈希，保证与下发时的展开哈希不一致从而拒绝旧录制覆盖。
 */
@Service
public class CaseContentHasher {

    @Resource private StepExpander stepExpander;

    public String hash(TestCase testCase) {
        String steps = testCase.getSteps();
        if (steps == null || steps.isBlank()) {
            return CaseContentDigest.digest(testCase, "");
        }
        String effective;
        try {
            effective = stepExpander.expandToJson(steps);
        } catch (RuntimeException e) {
            effective = steps;
        }
        return CaseContentDigest.digest(testCase, effective);
    }
}