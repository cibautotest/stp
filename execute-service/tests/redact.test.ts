import { describe, it, expect } from 'vitest';
import { redactSecrets } from '../src/utils/redact.js';

describe('redactSecrets', () => {
  it('顶层敏感键的值被替换为 ***', () => {
    expect(redactSecrets({ KAFKA_PASSWORD: 'p@ss', PORT: 3001 })).toEqual({
      KAFKA_PASSWORD: '***',
      PORT: 3001,
    });
  });

  it('递归处理嵌套对象与数组', () => {
    const input = {
      db: { password: 'a', host: 'h' },
      list: [{ apiKey: 'k' }, { name: 'n' }],
    };
    expect(redactSecrets(input)).toEqual({
      db: { password: '***', host: 'h' },
      list: [{ apiKey: '***' }, { name: 'n' }],
    });
  });

  it('带凭据的 URL 只遮蔽凭据部分', () => {
    expect(redactSecrets({ REDIS_URL: 'redis://user:secret@host:6379/0' })).toEqual({
      REDIS_URL: 'redis://***@host:6379/0',
    });
    expect(redactSecrets({ PLATFORM_BASE_URL: 'http://localhost:8080' })).toEqual({
      PLATFORM_BASE_URL: 'http://localhost:8080',
    });
  });

  it('普通键不受影响，非字符串值原样保留', () => {
    const input = { name: 'engine', timeout: 5000, flag: true, nil: null };
    expect(redactSecrets(input)).toEqual(input);
    expect(redactSecrets('plain')).toBe('plain');
    expect(redactSecrets(null)).toBeNull();
  });

  it('不修改原对象', () => {
    const input = { kafka: { password: 'secret' } };
    redactSecrets(input);
    expect(input.kafka.password).toBe('secret');
  });
});
