import { useCallback, useEffect, useRef, useState } from 'react';
import type { DragEvent } from 'react';
import {
  ArrowDown,
  ArrowUp,
  CheckCircle2,
  Copy,
  FileText,
  History,
  Loader2,
  RefreshCw,
  Square,
  UploadCloud,
  AlertCircle,
  Sparkles,
} from 'lucide-react';
import {
  PARSE_STATUS_LABELS,
  ROLE_LABELS,
  diagnosisApi,
  formatDateTime,
  resumeApi,
} from '../lib/api';
import type {
  DiagnosisChunkPayload,
  DiagnosisDonePayload,
  DiagnosisErrorPayload,
  DiagnosisTaskSummaryResponse,
  ResumeListItemResponse,
  TargetRole,
} from '../lib/api';
import { useSseStream } from '../hooks/useSseStream';
import { useAuth } from '../context/AuthContext';
import { MarkdownReport } from '../components/MarkdownReport';

const MAX_FILE_BYTES = 5 * 1024 * 1024;

export default function WorkspacePage() {
  const { refreshMe } = useAuth();
  const { isStreaming, start, cancel } = useSseStream();

  const [resumes, setResumes] = useState<ResumeListItemResponse[]>([]);
  const [selectedResumeId, setSelectedResumeId] = useState<number | null>(null);
  const [targetRole, setTargetRole] = useState<TargetRole>('Java_Backend');
  const [jdText, setJdText] = useState('');

  const [uploading, setUploading] = useState(false);
  const [dragActive, setDragActive] = useState(false);
  const [listLoading, setListLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [report, setReport] = useState('');
  const [taskId, setTaskId] = useState<number | null>(null);
  const [cached, setCached] = useState(false);
  const [done, setDone] = useState(false);
  const [copied, setCopied] = useState(false);

  const [history, setHistory] = useState<DiagnosisTaskSummaryResponse[]>([]);
  const [historyLoading, setHistoryLoading] = useState(true);
  const [detailLoading, setDetailLoading] = useState(false);
  const selectedHistoryRef = useRef(false);

  const fileInputRef = useRef<HTMLInputElement>(null);
  const pollTimersRef = useRef<Map<number, number>>(new Map());
  const reportBodyRef = useRef<HTMLDivElement>(null);
  const stickToBottomRef = useRef(true);
  const [scrollMetrics, setScrollMetrics] = useState({
    canScroll: false,
    nearBottom: true,
    scrolledFar: false,
  });

  const syncScrollMetrics = useCallback(() => {
    const el = reportBodyRef.current;
    if (!el) return;
    const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight <= 80;
    stickToBottomRef.current = nearBottom;
    const next = {
      canScroll: el.scrollHeight > el.clientHeight + 1,
      nearBottom,
      scrolledFar: el.scrollTop > 240,
    };
    setScrollMetrics((prev) =>
      prev.canScroll === next.canScroll &&
      prev.nearBottom === next.nearBottom &&
      prev.scrolledFar === next.scrolledFar
        ? prev
        : next,
    );
  }, []);

  useEffect(() => {
    const el = reportBodyRef.current;
    if (!el) return;
    if (isStreaming && stickToBottomRef.current) {
      el.scrollTop = el.scrollHeight;
    }
    syncScrollMetrics();
  }, [report, isStreaming, detailLoading, syncScrollMetrics]);

  const stopPolling = useCallback((id: number) => {
    const timer = pollTimersRef.current.get(id);
    if (timer !== undefined) {
      window.clearTimeout(timer);
      pollTimersRef.current.delete(id);
    }
  }, []);

  const pollResumeStatus = useCallback(
    (id: number) => {
      stopPolling(id);
      const tick = async () => {
        try {
          const detail = await resumeApi.detail(id);
          setResumes((prev) =>
            prev.map((r) => (r.id === id ? { ...r, parseStatus: detail.parseStatus } : r)),
          );
          if (detail.parseStatus === 'PENDING' || detail.parseStatus === 'PARSING') {
            const timer = window.setTimeout(tick, 1500);
            pollTimersRef.current.set(id, timer);
          }
        } catch {
          // 轮询失败不中断用户操作，静默停止该条轮询
        }
      };
      void tick();
    },
    [stopPolling],
  );

  const refreshHistory = useCallback(async () => {
    const list = await diagnosisApi.list();
    setHistory(list);
    return list;
  }, []);

  useEffect(() => {
    let cancelled = false;

    async function loadResumes() {
      try {
        const list = await resumeApi.list();
        if (cancelled) return;
        setResumes(list);
        if (list.length > 0) {
          setSelectedResumeId(list[0].id);
          list
            .filter((r) => r.parseStatus === 'PENDING' || r.parseStatus === 'PARSING')
            .forEach((r) => pollResumeStatus(r.id));
        }
      } catch (err) {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : '获取简历列表失败');
        }
      } finally {
        if (!cancelled) setListLoading(false);
      }
    }

    async function loadHistoryAndRestore() {
      try {
        const list = await diagnosisApi.list();
        if (cancelled) return;
        setHistory(list);
        const latestSuccess = list.find((item) => item.status === 'SUCCESS');
        if (latestSuccess && !selectedHistoryRef.current) {
          const detail = await diagnosisApi.detail(latestSuccess.taskId);
          if (!cancelled && !selectedHistoryRef.current) {
            setReport(detail.reportContent ?? '');
            setTaskId(detail.id);
            setDone(true);
          }
        }
      } catch {
        // 历史列表加载失败不阻塞新诊断流程
      } finally {
        if (!cancelled) setHistoryLoading(false);
      }
    }

    void loadResumes();
    void loadHistoryAndRestore();
    const timers = pollTimersRef.current;
    return () => {
      cancelled = true;
      timers.forEach((t) => window.clearTimeout(t));
      timers.clear();
    };
  }, [pollResumeStatus]);

  const handleUpload = async (file: File) => {
    setError(null);
    if (!file.name.toLowerCase().endsWith('.pdf') && file.type !== 'application/pdf') {
      setError('仅支持上传 PDF 格式的简历文件');
      return;
    }
    if (file.size > MAX_FILE_BYTES) {
      setError('PDF 文件大小不能超过 5MB');
      return;
    }
    setUploading(true);
    try {
      const detail = await resumeApi.upload(file);
      const list = await resumeApi.list();
      setResumes(list);
      setSelectedResumeId(detail.id);
      if (detail.parseStatus === 'PENDING' || detail.parseStatus === 'PARSING') {
        pollResumeStatus(detail.id);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : '简历上传失败');
    } finally {
      setUploading(false);
      if (fileInputRef.current) fileInputRef.current.value = '';
    }
  };

  const onDrop = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    setDragActive(false);
    if (uploading || isStreaming) return;
    const file = e.dataTransfer.files?.[0];
    if (file) void handleUpload(file);
  };

  const selectedResume = resumes.find((r) => r.id === selectedResumeId) ?? null;
  const canStart =
    !!selectedResume && selectedResume.parseStatus === 'SUCCESS' && !isStreaming && !uploading;

  const handleStartDiagnosis = async () => {
    if (!canStart || !selectedResume) return;
    selectedHistoryRef.current = true;
    setError(null);
    setReport('');
    setTaskId(null);
    setCached(false);
    setDone(false);
    setCopied(false);
    stickToBottomRef.current = true;
    if (reportBodyRef.current) reportBodyRef.current.scrollTop = 0;

    try {
      await start({
        url: '/api/diagnosis/stream',
        body: {
          resumeId: selectedResume.id,
          targetRole,
          jdText: jdText.trim() ? jdText.trim() : undefined,
        },
        onEvent: (event, data) => {
          if (event === 'chunk') {
            const payload = data as DiagnosisChunkPayload;
            setTaskId(payload.taskId);
            if (payload.cached) setCached(true);
            setReport((prev) => prev + (payload.content ?? ''));
          } else if (event === 'done') {
            const payload = data as DiagnosisDonePayload;
            setTaskId(payload.taskId);
            setCached(payload.cached);
            setDone(true);
            void refreshMe();
            void refreshHistory().catch(() => {});
          } else if (event === 'error') {
            const payload = data as DiagnosisErrorPayload;
            setError(payload?.message || '诊断过程中出现异常');
            void refreshMe();
          }
        },
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : '流式诊断连接中断');
    } finally {
      void refreshMe();
      void refreshHistory().catch(() => {});
    }
  };

  const handleSelectHistory = async (item: DiagnosisTaskSummaryResponse) => {
    if (isStreaming || detailLoading) return;
    selectedHistoryRef.current = true;
    setError(null);
    setDetailLoading(true);
    setCopied(false);
    try {
      const detail = await diagnosisApi.detail(item.taskId);
      setReport(detail.reportContent ?? '');
      setTaskId(detail.id);
      setCached(false);
      setDone(detail.status === 'SUCCESS');
      if (reportBodyRef.current) reportBodyRef.current.scrollTop = 0;
      if (item.resumeId) setSelectedResumeId(item.resumeId);
      if (item.targetRole === 'Java_Backend' || item.targetRole === 'AI_Agent') {
        setTargetRole(item.targetRole);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : '加载历史诊断报告失败');
    } finally {
      setDetailLoading(false);
    }
  };

  const handleCopy = async () => {
    if (!report) return;
    try {
      await navigator.clipboard.writeText(report);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      setError('复制失败，请手动选中报告文本复制');
    }
  };

  const handleScrollJump = () => {
    const el = reportBodyRef.current;
    if (!el) return;
    if (isStreaming) {
      stickToBottomRef.current = true;
      el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
    } else {
      el.scrollTo({ top: 0, behavior: 'smooth' });
    }
  };

  const showScrollJump =
    scrollMetrics.canScroll && (!scrollMetrics.nearBottom || scrollMetrics.scrolledFar);

  return (
    <div className="grid grid-cols-1 items-start gap-5 lg:grid-cols-[380px_minmax(0,1fr)] lg:h-[calc(100vh-96px)] lg:items-stretch lg:overflow-hidden">
      <div className="thin-scrollbar space-y-4 lg:h-full lg:overflow-y-auto lg:pr-1">
        <section className="card-panel p-5">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold text-ink">简历文件</h2>
            <span className="text-xs text-faint">PDF · ≤ 5MB</span>
          </div>

          <div
            onDragOver={(e) => {
              e.preventDefault();
              if (!uploading && !isStreaming) setDragActive(true);
            }}
            onDragLeave={() => setDragActive(false)}
            onDrop={onDrop}
            onClick={() => {
              if (!uploading && !isStreaming) fileInputRef.current?.click();
            }}
            role="button"
            tabIndex={0}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !uploading) fileInputRef.current?.click();
            }}
            className={`mt-3 cursor-pointer rounded-md border border-dashed px-4 py-6 text-center transition-colors ${
              dragActive
                ? 'border-brand bg-brand-soft'
                : 'border-line bg-canvas hover:border-brand-border hover:bg-brand-soft/40'
            } ${uploading || isStreaming ? 'pointer-events-none opacity-60' : ''}`}
          >
            <input
              ref={fileInputRef}
              type="file"
              accept="application/pdf,.pdf"
              className="hidden"
              onChange={(e) => {
                const file = e.target.files?.[0];
                if (file) void handleUpload(file);
              }}
            />
            <div className="mx-auto flex h-9 w-9 items-center justify-center rounded-full bg-white text-brand shadow-sm">
              {uploading ? <Loader2 size={18} className="animate-spin" /> : <UploadCloud size={18} />}
            </div>
            <p className="mt-2.5 text-sm font-medium text-ink">
              {uploading ? '正在上传并解析简历...' : '拖拽 PDF 到此处，或点击上传'}
            </p>
            <p className="mt-1 text-xs text-faint">上传后自动解析简历结构与项目经历</p>
          </div>

          <div className="mt-4">
            <div className="mb-2 flex items-center justify-between text-xs text-muted">
              <span>历史简历</span>
              <span>{resumes.length} 份</span>
            </div>

            {listLoading ? (
              <div className="py-4 text-center text-xs text-faint">加载中...</div>
            ) : resumes.length === 0 ? (
              <div className="rounded-md border border-dashed border-line py-4 text-center text-xs text-faint">
                暂无简历，请先上传一份 PDF
              </div>
            ) : (
              <ul className="max-h-[240px] space-y-1.5 overflow-y-auto pr-0.5">
                {resumes.map((item) => {
                  const active = item.id === selectedResumeId;
                  const parsing = item.parseStatus === 'PENDING' || item.parseStatus === 'PARSING';
                  return (
                    <li key={item.id}>
                      <button
                        type="button"
                        onClick={() => {
                          setSelectedResumeId(item.id);
                          if (parsing) pollResumeStatus(item.id);
                        }}
                        className={`flex w-full items-center justify-between gap-2 rounded-md border px-3 py-2.5 text-left transition-colors ${
                          active
                            ? 'border-brand-border bg-brand-soft/70'
                            : 'border-transparent bg-canvas hover:bg-canvas/60'
                        }`}
                      >
                        <div className="flex min-w-0 items-center gap-2.5">
                          <FileText size={15} className={active ? 'text-brand' : 'text-faint'} />
                          <span className="truncate text-xs font-medium text-ink" title={item.fileName}>
                            {item.fileName}
                          </span>
                        </div>
                        <span
                          className={`flex shrink-0 items-center gap-1 text-[11px] ${
                            item.parseStatus === 'SUCCESS'
                              ? 'text-brand'
                              : item.parseStatus === 'FAILED'
                                ? 'text-red-600'
                                : 'text-amber-600'
                          }`}
                        >
                          {parsing && <Loader2 size={11} className="animate-spin" />}
                          {item.parseStatus === 'SUCCESS' && <CheckCircle2 size={11} />}
                          {PARSE_STATUS_LABELS[item.parseStatus] || item.parseStatus}
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </div>
        </section>

        <section className="card-panel space-y-4 p-5">
          <div>
            <label className="mb-2 block text-sm font-semibold text-ink">目标岗位</label>
            <div className="grid grid-cols-2 gap-2">
              {(Object.keys(ROLE_LABELS) as TargetRole[]).map((role) => (
                <button
                  key={role}
                  type="button"
                  onClick={() => setTargetRole(role)}
                  className={`rounded-md border px-3 py-2.5 text-xs font-medium transition-colors ${
                    targetRole === role
                      ? 'border-brand bg-brand-soft text-brand'
                      : 'border-line bg-white text-muted hover:border-brand-border hover:text-ink'
                  }`}
                >
                  {ROLE_LABELS[role]}
                  <span className="mt-0.5 block text-[11px] font-normal text-faint">{role}</span>
                </button>
              ))}
            </div>
          </div>

          <div>
            <div className="mb-2 flex items-center justify-between">
              <label htmlFor="jd-text" className="text-sm font-semibold text-ink">
                岗位 JD 描述
              </label>
              <span className="text-xs text-faint">{jdText.length}/10000</span>
            </div>
            <textarea
              id="jd-text"
              rows={7}
              maxLength={10000}
              value={jdText}
              onChange={(e) => setJdText(e.target.value)}
              placeholder="粘贴目标岗位的职位描述（岗位职责 + 任职要求），诊断将围绕真实 JD 展开；留空则使用该岗位默认校招 JD。"
              className="input-field resize-y leading-relaxed"
            />
          </div>

          <div className="rounded-md bg-canvas px-3 py-2.5 text-xs leading-5 text-muted">
            新诊断消耗 <strong className="text-ink">20 积分</strong>；相同简历、岗位与 JD 命中历史结果时{' '}
            <strong className="text-brand">免费返回</strong>。
          </div>

          {isStreaming ? (
            <button type="button" onClick={cancel} className="btn-secondary w-full py-2.5">
              <Square size={13} /> 停止生成（本次将自动退款）
            </button>
          ) : (
            <button
              type="button"
              disabled={!canStart}
              onClick={() => void handleStartDiagnosis()}
              className="btn-primary w-full py-2.5"
            >
              <Sparkles size={15} />
              {!selectedResume
                ? '请先上传或选择简历'
                : selectedResume.parseStatus !== 'SUCCESS'
                  ? '等待简历解析完成后开始'
                  : '开始简历诊断（20 积分）'}
            </button>
          )}
        </section>

        <section className="card-panel p-5">
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ink">
              <History size={15} className="text-brand" /> 历史诊断记录
            </h2>
            <button
              type="button"
              onClick={() => void refreshHistory().catch(() => {})}
              disabled={isStreaming || historyLoading}
              title="刷新历史诊断列表"
              className="rounded p-1 text-muted hover:bg-canvas hover:text-ink disabled:opacity-50"
            >
              <RefreshCw size={13} className={historyLoading ? 'animate-spin' : ''} />
            </button>
          </div>

          <div className="mt-3">
            {historyLoading ? (
              <p className="py-4 text-center text-xs text-faint">加载中...</p>
            ) : history.length === 0 ? (
              <p className="rounded-md border border-dashed border-line py-4 text-center text-xs text-faint">
                暂无历史诊断，完成一次诊断后将自动保存在这里
              </p>
            ) : (
              <ul className="max-h-[300px] space-y-1.5 overflow-y-auto pr-0.5">
                {history.map((item) => {
                  const active = taskId === item.taskId && !!report;
                  return (
                    <li key={item.taskId}>
                      <button
                        type="button"
                        disabled={isStreaming || detailLoading}
                        onClick={() => void handleSelectHistory(item)}
                        title={item.jdPreview}
                        className={`w-full rounded-md border px-3 py-2.5 text-left transition-colors disabled:opacity-60 ${
                          active
                            ? 'border-brand-border bg-brand-soft/70'
                            : 'border-transparent bg-canvas hover:bg-canvas/60'
                        }`}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="truncate text-xs font-medium text-ink">{item.fileName}</span>
                          <span
                            className={`shrink-0 text-[11px] ${
                              item.status === 'SUCCESS'
                                ? 'text-brand'
                                : item.status === 'FAILED'
                                  ? 'text-red-600'
                                  : 'text-amber-600'
                            }`}
                          >
                            {item.status === 'SUCCESS'
                              ? '已完成'
                              : item.status === 'FAILED'
                                ? '已失败'
                                : '进行中'}
                          </span>
                        </div>
                        <div className="mt-1 truncate text-[11px] text-faint">
                          {ROLE_LABELS[item.targetRole] || item.targetRole} · {formatDateTime(item.createdAt)}
                        </div>
                        <div className="mt-1 line-clamp-1 text-[11px] text-muted">JD：{item.jdPreview}</div>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </div>
        </section>
      </div>

      <section className="card-panel relative flex min-h-[680px] flex-col overflow-hidden lg:h-full lg:min-h-0">
        <div className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-line px-6 py-4">
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-base font-semibold text-ink">简历诊断报告</h1>
            {cached && (
              <span className="rounded border border-brand-border bg-brand-soft px-2 py-0.5 text-xs font-medium text-brand">
                命中缓存 · 免费
              </span>
            )}
            {taskId && <span className="text-xs text-faint">任务 #{taskId}</span>}
          </div>

          <div className="flex items-center gap-2">
            {isStreaming && (
              <span className="flex items-center gap-1.5 text-xs text-brand">
                <Loader2 size={13} className="animate-spin" /> 正在生成报告...
              </span>
            )}
            {!isStreaming && detailLoading && (
              <span className="flex items-center gap-1.5 text-xs text-muted">
                <Loader2 size={13} className="animate-spin" /> 正在加载历史报告...
              </span>
            )}
            <button
              type="button"
              onClick={() => void handleCopy()}
              disabled={!report}
              className="btn-secondary px-3 py-1.5 text-xs"
            >
              {copied ? <CheckCircle2 size={13} className="text-brand" /> : <Copy size={13} />}
              {copied ? '已复制' : '一键复制'}
            </button>
          </div>
        </div>

        {error && (
          <div className="mx-6 mt-4 flex shrink-0 items-start gap-2 rounded-md border border-red-200 bg-red-50 px-4 py-3 text-xs text-red-700">
            <AlertCircle size={15} className="mt-0.5 shrink-0" />
            <span>{error}</span>
          </div>
        )}

        <div
          ref={reportBodyRef}
          onScroll={syncScrollMetrics}
          className="thin-scrollbar min-h-0 flex-1 overflow-y-auto px-6 py-6 sm:px-8"
        >
          {report ? (
            <>
              <MarkdownReport content={report} />
              {isStreaming && (
                <span className="mt-1 inline-block h-4 w-1.5 animate-pulse bg-brand align-middle" />
              )}
              {done && !isStreaming && (
                <div className="mt-8 flex items-center justify-between border-t border-line pt-4 text-xs text-muted">
                  <span>报告已生成完毕，积分余额已自动刷新。</span>
                  <span>满意这份报告？前往「模拟面试」让面试官深挖你的项目。</span>
                </div>
              )}
            </>
          ) : (
            <div className="flex h-full min-h-[480px] flex-col items-center justify-center text-center">
              <div className="flex h-12 w-12 items-center justify-center rounded-lg border border-line bg-canvas text-faint">
                <FileText size={22} />
              </div>
              <h3 className="mt-4 text-sm font-medium text-ink">
                {isStreaming
                  ? '模型正在读取简历与岗位知识库...'
                  : detailLoading
                    ? '正在加载历史诊断报告...'
                    : taskId !== null
                      ? `任务 #${taskId} 未生成完整报告（失败任务积分已自动退回）`
                      : '诊断报告将在这里实时呈现'}
              </h3>
              {!isStreaming && !detailLoading && taskId === null && (
                <p className="mt-2 max-w-sm text-xs leading-6 text-muted">
                  在左侧选择一份已解析完成的 PDF 简历、目标岗位并粘贴 JD，点击「开始简历诊断」即可获取岗位匹配度、问题定位与 STAR 改写建议。
                </p>
              )}
            </div>
          )}
        </div>

        {showScrollJump && (
          <button
            type="button"
            onClick={handleScrollJump}
            className="absolute bottom-5 right-6 z-10 flex items-center gap-1.5 rounded-full border border-line bg-white/95 px-3 py-1.5 text-xs font-medium text-muted shadow-md transition-colors hover:border-brand-border hover:text-brand"
          >
            {isStreaming ? <ArrowDown size={13} /> : <ArrowUp size={13} />}
            {isStreaming ? '回到底部' : '回到顶部'}
          </button>
        )}
      </section>
    </div>
  );
}
