import { ReportMergingTool } from '@midscene/core';
import path from 'node:path';
import { logger } from '../utils/logger.js';
import type { ReportManager } from './manager.js';
import type { ExecutionStore } from '../store/execution-store.js';

export interface MergeRequest {
  executionIds: string[];
  batchName?: string;
  /** executionId → 报告写盘文件名。写盘名是 `<用例名>-<时间戳>`、与 executionId 不同，调用方已知映射时传入；不传则按 executionId 查找 */
  reportFileNames?: Record<string, string>;
  /** 上传到平台时使用的报告 ID（由平台指定的合并报告，如 batch-<batchId>）；不传则用合并文件名 */
  reportId?: string;
}

export interface MergeResult {
  success: boolean;
  mergedReportPath: string | null;
  mergedReportUrl: string | null;
  error?: string;
}

/**
 * 批量报告合并器
 * 使用 Midscene 的 ReportMergingTool 将多个执行报告合并为一个 HTML 文件
 */
export class BatchReportMerger {
  private readonly reportManager: ReportManager;
  private readonly store: ExecutionStore;

  constructor(reportManager: ReportManager, store: ExecutionStore) {
    this.reportManager = reportManager;
    this.store = store;
  }

  /**
   * 合并多个执行报告
   */
  async mergeReports(request: MergeRequest): Promise<MergeResult> {
    const { executionIds, batchName } = request;

    if (!executionIds || executionIds.length === 0) {
      return {
        success: false,
        mergedReportPath: null,
        mergedReportUrl: null,
        error: 'executionIds 不能为空',
      };
    }

    const mergingTool = new ReportMergingTool();
    let appendedCount = 0;

    for (const executionId of executionIds) {
      // HTTP 模式的调用方不知道写盘文件名，回退到执行记录上记下的文件名
      const record = this.store.get(executionId);
      const reportPath = this.reportManager.getReportPath(
        request.reportFileNames?.[executionId] ?? record?.reportFileName ?? executionId,
      );

      if (!reportPath) {
        logger.warn({ executionId }, '报告文件不存在，跳过合并');
        continue;
      }

      let testStatus: 'passed' | 'failed' | 'timedOut' | 'skipped' | 'interrupted' = 'passed';
      let testTitle = executionId;
      let testDescription = '';
      let testDuration = 0;

      if (record) {
        testTitle = record.input.name || executionId;
        testDescription = `执行ID: ${executionId}`;
        testDuration = record.duration ?? 0;

        const status = record.status.toLowerCase();
        if (status === 'failed' || status === 'cancelled') {
          testStatus = 'failed';
        } else if (status === 'completed') {
          testStatus = 'passed';
        } else if (status === 'timedout') {
          testStatus = 'timedOut';
        } else {
          testStatus = 'interrupted';
        }
      }

      mergingTool.append({
        reportFilePath: reportPath,
        reportAttributes: {
          testId: executionId,
          testTitle,
          testDescription,
          testDuration,
          testStatus,
        },
      });

      appendedCount++;
    }

    if (appendedCount === 0) {
      return {
        success: false,
        mergedReportPath: null,
        mergedReportUrl: null,
        error: '没有可合并的报告文件',
      };
    }

    try {
      const fileName = batchName || `batch-${Date.now()}`;
      const mergedPath = mergingTool.mergeReports(fileName, { overwrite: true });

      if (!mergedPath) {
        return {
          success: false,
          mergedReportPath: null,
          mergedReportUrl: null,
          error: '合并报告生成失败',
        };
      }

      // 提取文件名作为标识（平台指定报告 ID 时以平台为准）
      const mergedFileName = path.basename(mergedPath, '.html');
      const reportId = request.reportId ?? mergedFileName;
      const mergedUrl = await this.reportManager.uploadReportFile(reportId, mergedPath);

      logger.info(
        { appendedCount, mergedPath, reportId, mergedUrl },
        '批量报告合并完成',
      );

      return {
        success: true,
        mergedReportPath: reportId,
        mergedReportUrl: mergedUrl,
      };
    } catch (err: any) {
      logger.error({ err }, '批量报告合并失败');
      return {
        success: false,
        mergedReportPath: null,
        mergedReportUrl: null,
        error: `合并失败: ${err.message}`,
      };
    }
  }
}
