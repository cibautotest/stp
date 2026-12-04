import type { FastifyInstance } from 'fastify';
import type { Orchestrator } from '../../core/orchestrator.js';
import { statusParamsSchema } from '../schemas.js';
import { createLogger } from '../../utils/logger.js';
import { AppError, NotFoundError, ValidationError } from '../../utils/errors.js';
import {
  statusParamsJsonSchema,
  statusResponse200,
  errorResponse400,
  errorResponse404,
  errorResponse500,
} from '../openapi-schemas.js';

const log = createLogger('Route:Status');

/**
 * 状态查询失败时的 HTTP 状态码：
 * - AppError 保留自身语义（记录不存在 = 404）
 * - 其他未知异常一律 500，避免把引擎内部错误伪装成「任务不存在」，
 *   导致平台把仍在执行的任务误判为丢失。
 */
export function errorStatusCode(err: unknown): 400 | 404 | 500 {
  if (err instanceof NotFoundError) return 404;
  if (err instanceof ValidationError) return 400;
  return 500;
}

export async function statusRoutes(server: FastifyInstance, orchestrator: Orchestrator): Promise<void> {
  server.get('/execute/:executionId/status', {
    schema: {
      description: '查询指定执行ID的任务状态、进度、耗时等信息',
      tags: ['Execute'],
      summary: '查询执行状态',
      params: statusParamsJsonSchema,
      response: {
        200: statusResponse200,
        400: errorResponse400,
        404: errorResponse404,
        500: errorResponse500,
      },
    },
  }, async (request, reply) => {
    const params = statusParamsSchema.safeParse(request.params);
    if (!params.success) {
      return reply.code(400).send({ error: 'VALIDATION_ERROR', details: params.error.format() });
    }

    try {
      const status = await orchestrator.getStatus(params.data.executionId);
      return reply.send(status);
    } catch (err) {
      const statusCode = errorStatusCode(err);
      log.warn(
        { executionId: params.data.executionId, statusCode },
        statusCode === 404 ? '查询执行状态失败（记录不存在）' : '查询执行状态失败',
      );
      return reply.code(statusCode).send({
        error: err instanceof AppError ? err.code : 'INTERNAL_ERROR',
        message: (err as Error).message,
      });
    }
  });
}
