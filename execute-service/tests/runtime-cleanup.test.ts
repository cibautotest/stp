/**
 * 启动期运行态残留清理单测
 * 覆盖点：只删除约定目录（midscene_run/{cache,dump,downloads} 与 _tmp_*），
 *         不碰报告目录与其它文件；目录不存在时不报错
 */
import { describe, it, expect, beforeEach } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { cleanupRuntimeArtifacts, resolveRuntimeArtifacts } from '../src/utils/runtime-cleanup.js';

function makeTree(root: string): void {
  const mk = (rel: string) => {
    const abs = path.join(root, rel);
    fs.mkdirSync(abs, { recursive: true });
    fs.writeFileSync(path.join(abs, 'x.txt'), 'x');
  };
  mk('midscene_run/cache');
  mk('midscene_run/dump/sub');
  mk('midscene_run/downloads');
  mk('midscene_run/report');
  mk('midscene_run/other');
  mk('_tmp_123_abc');
  mk('src');
  fs.writeFileSync(path.join(root, 'keep.txt'), 'keep');
}

describe('resolveRuntimeArtifacts', () => {
  it('仅列出 cache/dump/downloads 与 _tmp_* 目录，排除 report 与普通目录', async () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-rc-'));
    try {
      makeTree(root);
      const rels = (await resolveRuntimeArtifacts(root)).map((p) => path.relative(root, p).replace(/\\/g, '/')).sort();
      expect(rels).toEqual([
        '_tmp_123_abc',
        'midscene_run/cache',
        'midscene_run/downloads',
        'midscene_run/dump',
      ]);
    } finally {
      fs.rmSync(root, { recursive: true, force: true });
    }
  });

  it('不存在的路径不报错，返回空数组', async () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-rc-'));
    try {
      expect(await resolveRuntimeArtifacts(root)).toEqual([]);
    } finally {
      fs.rmSync(root, { recursive: true, force: true });
    }
  });
});

describe('cleanupRuntimeArtifacts', () => {
  let root: string;
  beforeEach(() => {
    root = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-rc-'));
    makeTree(root);
  });

  it('删除残留目录并保留报告目录、源码与普通文件', async () => {
    const removed = await cleanupRuntimeArtifacts(root);
    expect(removed).toHaveLength(4);
    for (const rel of ['midscene_run/cache', 'midscene_run/dump', 'midscene_run/downloads', '_tmp_123_abc']) {
      expect(fs.existsSync(path.join(root, rel))).toBe(false);
    }
    for (const rel of ['midscene_run/report/x.txt', 'midscene_run/other/x.txt', 'src/x.txt', 'keep.txt']) {
      expect(fs.existsSync(path.join(root, rel))).toBe(true);
    }
  });

  it('重复执行幂等：第二次无任何删除', async () => {
    await cleanupRuntimeArtifacts(root);
    expect(await cleanupRuntimeArtifacts(root)).toEqual([]);
  });
});
