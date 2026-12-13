/**
 * 日志按天滚动 / 保留期清理单测
 * 覆盖点：滚动文件名使用本地日期；多次写入追加同一文件；pruneOldLogs 仅删除超过保留期且符合命名的文件
 */
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { DailyLogStream, pruneOldLogs } from '../src/utils/logger.js';

const DAY = 24 * 60 * 60 * 1000;

function touch(file: string, ageDays: number): void {
  fs.writeFileSync(file, 'x');
  const t = new Date(Date.now() - ageDays * DAY);
  fs.utimesSync(file, t, t);
}

describe('DailyLogStream', () => {
  let dir: string;
  beforeEach(() => { dir = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-log-')); });
  afterEach(() => { fs.rmSync(dir, { recursive: true, force: true }); });

  it('写入到按本地日期命名的文件', async () => {
    const s = new DailyLogStream(dir, 'svc');
    s.write('hello\n');
    await new Promise<void>((r) => s.end(r));
    const d = new Date();
    const p = (n: number) => String(n).padStart(2, '0');
    const name = `svc-${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}.log`;
    expect(fs.readFileSync(path.join(dir, name), 'utf8')).toBe('hello\n');
  });

  it('同一流多次写入追加到同一文件', async () => {
    const s = new DailyLogStream(dir, 'svc');
    s.write('a\n');
    s.write('b\n');
    await new Promise<void>((r) => s.end(r));
    const names = fs.readdirSync(dir);
    expect(names).toHaveLength(1);
    expect(fs.readFileSync(path.join(dir, names[0]), 'utf8')).toBe('a\nb\n');
  });
});

describe('pruneOldLogs', () => {
  let dir: string;
  beforeEach(() => { dir = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-log-')); });
  afterEach(() => { fs.rmSync(dir, { recursive: true, force: true }); });

  it('仅删除超过保留期且符合命名的滚动日志', () => {
    const now = new Date('2026-11-30T12:00:00');
    touch(path.join(dir, 'svc-2026-11-29.log'), 1);
    touch(path.join(dir, 'svc-2026-11-20.log'), 10);
    touch(path.join(dir, 'svc-2026-11-01.log'), 29);
    touch(path.join(dir, 'other-2026-11-01.log'), 29);
    touch(path.join(dir, 'svc.log'), 29);
    touch(path.join(dir, 'svc-2026-11-01.log.bak'), 29);

    const removed = pruneOldLogs(dir, 'svc', 7, now);

    expect(removed.sort()).toEqual(['svc-2026-11-01.log', 'svc-2026-11-20.log']);
    expect(fs.readdirSync(dir).sort()).toEqual(['other-2026-11-01.log', 'svc-2026-11-01.log.bak', 'svc-2026-11-29.log', 'svc.log']);
  });

  it('目录不存在时返回空数组', () => {
    expect(pruneOldLogs(path.join(dir, 'missing'), 'svc', 7)).toEqual([]);
  });
});
