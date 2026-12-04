import { describe, expect, it } from 'vitest';
import vm from 'node:vm';
import { chromium, type Page } from 'playwright';
import { evaluateInPage, extractLocatePoint, probeSelectors } from '../src/recorder/dump-collector.js';

/**
 * 录制 selector 升级器回归测试（对应线上问题：录制脚本全部退化为绝对 xpath）：
 *   1. 浏览器端探测函数经 tsx(dev) 的 esbuild keepNames 注入 __name 调用后，
 *      直接 page.evaluate 会在页面内 ReferenceError → 探测静默失败；
 *   2. Midscene Locate 任务的元素坐标形态（center 为数组、rect 为对象）解析错误；
 *   3. 命中元素为按钮内的文本节点时，应上溯到交互元素生成 role+name。
 */

/** 模拟 Playwright：把函数源码放进干净上下文执行（浏览器内没有 esbuild 的 __name 辅助函数） */
const fakePage = {
  evaluate(fn: (arg: unknown) => unknown, arg: unknown) {
    const run = vm.runInNewContext(`(${fn.toString()})`) as (a: unknown) => unknown;
    return Promise.resolve(run(arg));
  },
} as unknown as Page;

describe('evaluateInPage（浏览器端函数序列化）', () => {
  // 模拟 tsx/esbuild keepNames 对函数的转换结果：内部函数声明被 __name(...) 包裹
  // @ts-expect-error __name 为 esbuild 运行时注入的辅助函数，源码中不存在
  const esbuildStyle = (input: { xs: number[] }) => {
    // @ts-expect-error 同上
    const double = __name((n: number) => n * 2, 'double');
    return input.xs.map(double);
  };

  it('直接 page.evaluate：含 __name 的函数在干净上下文抛 ReferenceError（问题复现）', () => {
    expect(() => fakePage.evaluate(esbuildStyle, { xs: [1, 2] })).toThrow(/__name/);
  });

  it('evaluateInPage：中和 __name 后函数可正常执行', async () => {
    expect(await evaluateInPage(fakePage, esbuildStyle, { xs: [1, 2] })).toEqual([2, 4]);
  });
});

describe('extractLocatePoint（Locate 任务坐标提取）', () => {
  it('真实 dump 形态：center 为数组 + rect 为对象（Midscene 1.12.2）', () => {
    const point = extractLocatePoint({
      output: { element: { center: [415, 460], rect: { left: 275, top: 446, width: 282, height: 30 }, dpr: 1 } },
      hitBy: { from: 'Cache', context: {} },
    });
    expect(point).toEqual({ cx: 416, cy: 461, width: 282, height: 30 });
  });

  it('Plan 命中：只有 locatedPixelBbox [left, top, right, bottom]', () => {
    const point = extractLocatePoint({
      output: {},
      hitBy: { from: 'Plan', context: { locatedPixelBbox: [275, 446, 556, 475] } },
    });
    expect(point).toEqual({ cx: 415.5, cy: 460.5, width: 281, height: 29 });
  });

  it('仅有 rect 对象、无 center', () => {
    expect(extractLocatePoint({ output: { element: { rect: { x: 10, y: 20, width: 100, height: 40 } } } }))
      .toEqual({ cx: 60, cy: 40, width: 100, height: 40 });
  });

  it('无坐标信息 → null', () => {
    expect(extractLocatePoint({ output: {}, hitBy: { from: 'Cache', context: { xpath: '/html/body/div[1]' } } })).toBeNull();
    expect(extractLocatePoint({})).toBeNull();
    expect(extractLocatePoint({ output: { element: { rect: ['a', 'b', 'c'] } } })).toBeNull();
  });
});

describe('probeSelectors（浏览器内 selector 探测）', () => {
  const launch = async () => {
    const browser = await chromium.launch({ headless: true, channel: 'chrome' });
    const page = await browser.newPage({ viewport: { width: 1280, height: 960 } });
    return { browser, page };
  };

  it(
    '按钮内文本节点 → 上溯到 button，首选 role=button[name]，短文本作为后续候选',
    async () => {
      const { browser, page } = await launch();
      try {
        await page.setContent('<form><button type="button"><span>登 录</span></button></form>');
        const sels = await evaluateInPage(page, probeSelectors, { xpath: '/html/body/form[1]/button[1]/span[1]' });
        expect(sels).toEqual(['role=button[name="登 录"]', 'text="登 录"']);
        // 生成的 selector 可被 Playwright 直接定位且唯一
        expect(await page.locator(sels![0]).count()).toBe(1);
      } finally {
        await browser.close();
      }
    },
    60_000,
  );

  it(
    '输入框：label 关联的可达名称 → role=textbox[name]，placeholder 次选，动态 id 排除',
    async () => {
      const { browser, page } = await launch();
      try {
        await page.setContent(`
          <form>
            <label for="el-id-3453-8">用户名</label>
            <input id="el-id-3453-8" type="text" placeholder="用户名">
          </form>`);
        const sels = await evaluateInPage(page, probeSelectors, { xpath: '/html/body/form[1]/input[1]' });
        expect(sels).toEqual(['role=textbox[name="用户名"]', '[placeholder="用户名"]']);
        expect(sels!.some((s) => s.includes('el-id-'))).toBe(false);
      } finally {
        await browser.close();
      }
    },
    60_000,
  );

  it(
    '坐标反查：页面绝对坐标（含滚动偏移）且命中元素与预期尺寸一致时仍可定位',
    async () => {
      const { browser, page } = await launch();
      try {
        await page.setContent('<div style="height:3000px"></div><button id="ok" type="button" style="width:120px;height:40px;display:block">提交</button>');
        await page.locator('#ok').scrollIntoViewIfNeeded();
        const box = (await page.locator('#ok').boundingBox())!; // 视口坐标
        const scrollY = await page.evaluate(() => window.scrollY);
        expect(scrollY).toBeGreaterThan(0);
        // 以页面绝对坐标（视口坐标 + 滚动偏移）传入，并携带预期尺寸
        const sels = await evaluateInPage(page, probeSelectors, {
          cx: box.x + box.width / 2,
          cy: box.y + box.height / 2 + scrollY,
          w: 120,
          h: 40,
        });
        expect(sels![0]).toBe('#ok');
      } finally {
        await browser.close();
      }
    },
    60_000,
  );
});
