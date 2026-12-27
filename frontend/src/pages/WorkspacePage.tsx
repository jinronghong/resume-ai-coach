import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { DragEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  AlertCircle,
  ArrowDown,
  ArrowUp,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Copy,
  Download,
  Eye,
  FileText,
  History,
  Loader2,
  MessageSquareText,
  Plus,
  RefreshCw,
  Sparkles,
  Square,
  Trash2,
  UploadCloud,
  X,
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
  ResumeDetailResponse,
  ResumeListItemResponse,
  TargetRole,
} from '../lib/api';
import { useSseStream } from '../hooks/useSseStream';
import { useAuth } from '../context/AuthContext';
import { MarkdownReport } from '../components/MarkdownReport';

const MAX_FILE_BYTES = 5 * 1024 * 1024;
const DIAGNOSIS_COST_CREDITS = 20;

export default function WorkspacePage() {
  const navigate = useNavigate();
  const { user, refreshMe } = useAuth();
  const { isStreaming, start, cancel } = useSseStream();

  const [resumes, setResumes] = useState<ResumeListItemResponse[]>([]);
  const [selectedResumeId, setSelectedResumeId] = useState<number | null>(null);
  const [targetRole, setTargetRole] = useState<TargetRole>('Java_Backend');
  const [jdText, setJdText] = useState('');

  const [uploading, setUploading] = useState(false);
  const [uploadExpanded, setUploadExpanded] = useState(false);
  const [leftTab, setLeftTab] = useState<'new' | 'history'>('new');
  const [dragActive, setDragActive] = useState(false);
  const [listLoading, setListLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [report, setReport] = useState('');
  const [taskId, setTaskId] = useState<number | null>(null);
  const [reportResumeId, setReportResumeId] = useState<number | null>(null);
  const [reportRole, setReportRole] = useState<TargetRole>('Java_Backend');
  const [cached, setCached] = useState(false);
  const [done, setDone] = useState(false);
  const [copied, setCopied] = useState(false);

  const [history, setHistory] = useState<DiagnosisTaskSummaryResponse[]>([]);
  const [historyLoading, setHistoryLoading] = useState(true);
  const [detailLoading, setDetailLoading] = useState(false);
  const selectedHistoryRef = useRef(false);

  const [reportJdText, setReportJdText] = useState<string | null>(null);
  const [jdExpanded, setJdExpanded] = useState(false);
  const [jdCopied, setJdCopied] = useState(false);

  const [previewResume, setPreviewResume] = useState<ResumeListItemResponse | null>(null);
  const [previewDetail, setPreviewDetail] = useState<ResumeDetailResponse | null>(null);
  const [previewTab, setPreviewTab] = useState<'text' | 'pdf'>('text');
  const [previewLoading, setPreviewLoading] = useState(false);
  const [pdfObjectUrl, setPdfObjectUrl] = useState<string | null>(null);
  const [pdfLoading, setPdfLoading] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [deletingResumeId, setDeletingResumeId] = useState<number | null>(null);
  const pdfObjectUrlRef = useRef<string | null>(null);
  const previewSessionRef = useRef(0);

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
            setReportJdText(detail.jdText);
            setJdExpanded(false);
            setTaskId(detail.id);
            setReportResumeId(detail.resumeId ?? latestSuccess.resumeId);
            if (detail.targetRole === 'Java_Backend' || detail.targetRole === 'AI_Agent') {
              setTargetRole(detail.targetRole);
              setReportRole(detail.targetRole);
            }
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

  useEffect(() => {
    return () => {
      if (pdfObjectUrlRef.current) URL.revokeObjectURL(pdfObjectUrlRef.current);
    };
  }, []);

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
  const hasParsedResume = resumes.some((r) => r.parseStatus === 'SUCCESS');
  const showDropZone = uploadExpanded || !hasParsedResume;
  const lowBalance = user !== null && user.balanceCredits < DIAGNOSIS_COST_CREDITS;

  const canStart =
    !!selectedResume && selectedResume.parseStatus === 'SUCCESS' && !isStreaming && !uploading;

  const handleStartDiagnosis = async () => {
    if (!canStart || !selectedResume) return;
    selectedHistoryRef.current = true;
    setError(null);
    setReport('');
    setTaskId(null);
    setReportResumeId(selectedResume.id);
    setReportRole(targetRole);
    setReportJdText(jdText.trim() || null);
    setJdExpanded(false);
    setJdCopied(false);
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
            void diagnosisApi
              .detail(payload.taskId)
              .then((d) => setReportJdText(d.jdText))
              .catch(() => {});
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
      setReportJdText(detail.jdText);
      setJdExpanded(false);
      setJdCopied(false);
      setTaskId(detail.id);
      setReportResumeId(detail.resumeId ?? item.resumeId);
      setCached(false);
      setDone(detail.status === 'SUCCESS');
      if (item.resumeId) setSelectedResumeId(item.resumeId);
      if (item.targetRole === 'Java_Backend' || item.targetRole === 'AI_Agent') {
        setTargetRole(item.targetRole);
        setReportRole(item.targetRole);
      }
      if (reportBodyRef.current) reportBodyRef.current.scrollTop = 0;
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

  const revokePdfUrl = () => {
    if (pdfObjectUrlRef.current) {
      URL.revokeObjectURL(pdfObjectUrlRef.current);
      pdfObjectUrlRef.current = null;
    }
    setPdfObjectUrl(null);
  };

  const closePreviewModal = () => {
    previewSessionRef.current += 1;
    revokePdfUrl();
    setPreviewResume(null);
    setPreviewDetail(null);
    setPreviewError(null);
  };

  const openPreviewModal = async (item: ResumeListItemResponse) => {
    const session = ++previewSessionRef.current;
    revokePdfUrl();
    setPreviewResume(item);
    setPreviewTab('text');
    setPreviewDetail(null);
    setPreviewError(null);
    setPreviewLoading(true);
    try {
      const detail = await resumeApi.detail(item.id);
      if (previewSessionRef.current === session) setPreviewDetail(detail);
    } catch (err) {
      if (previewSessionRef.current === session) {
        setPreviewError(err instanceof Error ? err.message : '加载简历文本失败');
      }
    } finally {
      if (previewSessionRef.current === session) setPreviewLoading(false);
    }
  };

  const switchPreviewTab = async (tab: 'text' | 'pdf') => {
    setPreviewTab(tab);
    setPreviewError(null);
    if (tab !== 'pdf' || pdfObjectUrlRef.current || !previewResume) return;
    const session = previewSessionRef.current;
    setPdfLoading(true);
    try {
      const url = await resumeApi.fetchPdfObjectUrl(previewResume.id);
      if (previewSessionRef.current !== session) {
        URL.revokeObjectURL(url);
        return;
      }
      pdfObjectUrlRef.current = url;
      setPdfObjectUrl(url);
    } catch (err) {
      if (previewSessionRef.current === session) {
        setPreviewError(err instanceof Error ? err.message : '加载原始 PDF 失败');
      }
    } finally {
      if (previewSessionRef.current === session) setPdfLoading(false);
    }
  };

  const handleDeleteResume = async (item: ResumeListItemResponse) => {
    const confirmed = window.confirm(
      `确认删除简历「${item.fileName}」？\n删除后不再出现在上传列表，不影响已有历史诊断报告。`,
    );
    if (!confirmed) return;
    setDeletingResumeId(item.id);
    setError(null);
    try {
      await resumeApi.remove(item.id);
      stopPolling(item.id);
      const list = await resumeApi.list();
      setResumes(list);
      if (selectedResumeId === item.id) {
        const next = list.find((r) => r.parseStatus === 'SUCCESS') ?? list[0] ?? null;
        setSelectedResumeId(next ? next.id : null);
      }
      if (previewResume?.id === item.id) closePreviewModal();
    } catch (err) {
      setError(err instanceof Error ? err.message : '删除简历失败');
    } finally {
      setDeletingResumeId(null);
    }
  };

  const handleCopyJd = async () => {
    if (!reportJdText) return;
    try {
      await navigator.clipboard.writeText(reportJdText);
      setJdCopied(true);
      window.setTimeout(() => setJdCopied(false), 2000);
    } catch {
      setError('复制 JD 失败，请手动选中复制');
    }
  };

  const handleReuseJd = () => {
    if (!reportJdText) return;
    setTargetRole(reportRole);
    setJdText(reportJdText);
    setLeftTab('new');
  };

  const handleExportMarkdown = () => {
    if (!report) return;
    const roleLabel = (ROLE_LABELS[reportRole] || reportRole || '通用岗位').replace(
      /[\\/:*?"<>|]+/g,
      '-',
    );
    const blob = new Blob([report], { type: 'text/markdown;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `简历诊断报告-${roleLabel}.md`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  };

  const handleGoInterview = () => {
    const resumeId = reportResumeId ?? selectedResumeId;
    if (!resumeId) return;
    navigate('/interview', { state: { resumeId, targetRole: reportRole } });
  };

  const reportSections = useMemo(() => {
    if (!report) return [];
    const list: string[] = [];
    const regex = /^##[ \t]+(.+?)[ \t]*#*[ \t]*$/gm;
    let match: RegExpExecArray | null;
    while ((match = regex.exec(report)) !== null) {
      const title = match[1].replace(/#+\s*$/, '').trim();
      if (title) list.push(title);
    }
    return list;
  }, [report]);

  const handleScrollToSection = (title: string, index: number) => {
    const container = reportBodyRef.current;
    if (!container) return;
    const headings = Array.from(container.querySelectorAll('h2'));
    const target =
      headings.find((el) => el.textContent?.trim() === title) ?? headings[index];
    if (!target) return;
    container.scrollTo({
      top:
        container.scrollTop +
        target.getBoundingClientRect().top -
        container.getBoundingClientRect().top -
        12,
      behavior: 'smooth',
    });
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

  const normalizedJdPreview = reportJdText ? reportJdText.replace(/\s+/g, ' ').trim() : '';

  return (
    <>
    <div className="grid grid-cols-1 items-start gap-5 lg:h-[calc(100vh-96px)] lg:grid-cols-[380px_minmax(0,1fr)] lg:items-stretch lg:overflow-hidden">
      <div className="thin-scrollbar space-y-4 lg:h-full lg:overflow-y-auto lg:pr-1">
        <div className="flex rounded-xl border border-line/90 bg-white p-1 shadow-[0_1px_3px_rgba(15,23,42,0.04)]">
          <button
            type="button"
            onClick={() => setLeftTab('new')}
            className={`flex-1 rounded-lg py-2 text-xs font-medium transition-colors ${
              leftTab === 'new'
                ? 'bg-brand-soft font-semibold text-brand'
                : 'text-muted hover:text-ink'
            }`}
          >
            新建诊断
          </button>
          <button
            type="button"
            onClick={() => setLeftTab('history')}
            className={`flex flex-1 items-center justify-center gap-1.5 rounded-lg py-2 text-xs font-medium transition-colors ${
              leftTab === 'history'
                ? 'bg-brand-soft font-semibold text-brand'
                : 'text-muted hover:text-ink'
            }`}
          >
            <span>历史记录</span>
            <span
              className={`rounded-full px-1.5 py-0.5 text-[10px] font-semibold leading-none ${
                leftTab === 'history' ? 'bg-brand text-white' : 'bg-canvas text-faint'
              }`}
            >
              {history.length}
            </span>
          </button>
        </div>

        {leftTab === 'new' ? (
          <>
            <section className="card-panel overflow-hidden p-5">
              <div className="-mx-5 -mt-5 mb-4 flex items-center justify-between border-b border-line bg-canvas/50 px-5 py-3.5">
                <h2 className="text-sm font-semibold text-ink">简历文件</h2>
                <span className="text-xs text-faint">PDF · ≤ 5MB</span>
              </div>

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

              {showDropZone ? (
                <div>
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
                    className={`cursor-pointer rounded-lg border border-dashed px-4 py-5 text-center transition-colors ${
                      dragActive
                        ? 'border-brand bg-brand-soft'
                        : 'border-line bg-canvas hover:border-brand-border hover:bg-brand-soft/40'
                    } ${uploading || isStreaming ? 'pointer-events-none opacity-60' : ''}`}
                  >
                    <div className="mx-auto flex h-9 w-9 items-center justify-center rounded-full bg-white text-brand shadow-sm">
                      {uploading ? <Loader2 size={18} className="animate-spin" /> : <UploadCloud size={18} />}
                    </div>
                    <p className="mt-2.5 text-sm font-medium text-ink">
                      {uploading ? '正在上传并解析简历...' : '拖拽 PDF 到此处，或点击上传'}
                    </p>
                    <p className="mt-1 text-xs text-faint">上传后自动解析简历结构与项目经历</p>
                  </div>
                  {hasParsedResume && (
                    <button
                      type="button"
                      onClick={() => setUploadExpanded(false)}
                      className="mt-2 flex items-center gap-1 text-xs text-faint hover:text-ink"
                    >
                      <ChevronDown size={13} className="rotate-180" /> 收起上传区
                    </button>
                  )}
                </div>
              ) : (
                <button
                  type="button"
                  disabled={uploading || isStreaming}
                  onClick={() => setUploadExpanded(true)}
                  className="flex w-full items-center justify-between rounded-lg border border-dashed border-line bg-canvas px-3.5 py-2.5 text-xs font-medium text-muted transition-colors hover:border-brand-border hover:text-brand disabled:opacity-60"
                >
                  <span className="flex items-center gap-1.5">
                    {uploading ? <Loader2 size={13} className="animate-spin" /> : <Plus size={14} />}
                    {uploading ? '正在上传并解析简历...' : '上传新 PDF 简历'}
                  </span>
                  <ChevronDown size={14} className="text-faint" />
                </button>
              )}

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
                  <ul className="thin-scrollbar max-h-[220px] space-y-1.5 overflow-y-auto pr-1">
                    {resumes.map((item) => {
                      const active = item.id === selectedResumeId;
                      const parsing = item.parseStatus === 'PENDING' || item.parseStatus === 'PARSING';
                      return (
                        <li
                          key={item.id}
                          className={`flex items-center gap-1 rounded-lg border transition-colors ${
                            active
                              ? 'border-brand-border bg-brand-soft/70'
                              : 'border-transparent bg-canvas hover:bg-canvas/60'
                          }`}
                        >
                          <button
                            type="button"
                            onClick={() => {
                              setSelectedResumeId(item.id);
                              if (parsing) pollResumeStatus(item.id);
                            }}
                            className="flex min-w-0 flex-1 items-center justify-between gap-2 py-2 pl-3 text-left"
                          >
                            <div className="flex min-w-0 items-center gap-2">
                              <FileText size={15} className={`shrink-0 ${active ? 'text-brand' : 'text-faint'}`} />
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
                              {PARSE_STATUS_LABELS[item.parseStatus] || item.parseStatus}
                            </span>
                          </button>
                          <div className="flex shrink-0 items-center gap-0.5 pr-2">
                            <button
                              type="button"
                              title="预览简历（解析文本 / 原始 PDF）"
                              onClick={(e) => {
                                e.stopPropagation();
                                void openPreviewModal(item);
                              }}
                              className="rounded p-1.5 text-faint transition-colors hover:bg-white hover:text-brand"
                            >
                              <Eye size={14} />
                            </button>
                            <button
                              type="button"
                              title="删除该简历（不影响已有历史报告）"
                              disabled={deletingResumeId === item.id || isStreaming}
                              onClick={(e) => {
                                e.stopPropagation();
                                void handleDeleteResume(item);
                              }}
                              className="rounded p-1.5 text-faint transition-colors hover:bg-white hover:text-red-600 disabled:opacity-50"
                            >
                              {deletingResumeId === item.id ? (
                                <Loader2 size={14} className="animate-spin" />
                              ) : (
                                <Trash2 size={14} />
                              )}
                            </button>
                          </div>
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
                      className={`rounded-lg border px-3 py-2.5 text-xs font-medium transition-colors ${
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
                  rows={6}
                  maxLength={10000}
                  value={jdText}
                  onChange={(e) => setJdText(e.target.value)}
                  placeholder="粘贴目标岗位的职位描述（岗位职责 + 任职要求），诊断将围绕真实 JD 展开；留空则使用该岗位默认校招 JD。"
                  className="input-field resize-y leading-relaxed"
                />
              </div>

              <div className="rounded-lg bg-canvas px-3 py-2.5 text-xs leading-5 text-muted">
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

              {lowBalance && (
                <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2.5 text-xs leading-5 text-amber-800">
                  <div className="flex items-center justify-between gap-2">
                    <span>当前可用积分不足 20，新诊断可能无法预扣积分。</span>
                    <Link
                      to="/wallet"
                      className="shrink-0 font-medium text-amber-900 underline decoration-amber-300 underline-offset-2 hover:text-amber-700"
                    >
                      前往充值 →
                    </Link>
                  </div>
                  <p className="mt-0.5 text-[11px] text-amber-700/90">
                    提示：命中相同简历 + JD 历史缓存时仍可免费查看。
                  </p>
                </div>
              )}
            </section>
          </>
        ) : (
          <section className="card-panel overflow-hidden p-5">
            <div className="-mx-5 -mt-5 mb-3 flex items-center justify-between border-b border-line bg-canvas/50 px-5 py-3.5">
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

            <p className="mb-3 text-[11px] text-faint">点击任意记录，右侧立即回显完整诊断报告</p>

            {historyLoading ? (
              <p className="py-6 text-center text-xs text-faint">加载中...</p>
            ) : history.length === 0 ? (
              <p className="rounded-md border border-dashed border-line py-5 text-center text-xs text-faint">
                暂无历史诊断，完成一次诊断后将自动保存在这里
              </p>
            ) : (
              <ul className="space-y-2">
                {history.map((item) => {
                  const active = taskId === item.taskId && !!report;
                  return (
                    <li key={item.taskId}>
                      <button
                        type="button"
                        disabled={isStreaming || detailLoading}
                        onClick={() => void handleSelectHistory(item)}
                        title={item.jdPreview}
                        className={`w-full rounded-lg border px-3 py-2.5 text-left transition-colors disabled:opacity-60 ${
                          active
                            ? 'border-brand-border bg-brand-soft/70'
                            : 'border-transparent bg-canvas hover:bg-canvas/70'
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
                        <div className="mt-1 text-[11px] text-faint">
                          {ROLE_LABELS[item.targetRole] || item.targetRole} · {formatDateTime(item.createdAt)}
                        </div>
                        <div className="mt-1 line-clamp-1 text-[11px] text-muted">JD：{item.jdPreview}</div>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </section>
        )}
      </div>

      <section className="card-panel relative flex min-h-[680px] flex-col overflow-hidden lg:h-full lg:min-h-0">
        <div className="shrink-0 border-b border-line bg-canvas/50 px-5 py-3.5 sm:px-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2.5">
              <h1 className="text-base font-semibold text-ink">简历诊断报告</h1>
              {cached && (
                <span className="rounded-md border border-brand-border bg-brand-soft px-2 py-0.5 text-xs font-medium text-brand">
                  命中缓存 · 免费
                </span>
              )}
              {taskId && <span className="text-xs text-faint">任务 #{taskId}</span>}
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {isStreaming && (
                <span className="mr-1 flex items-center gap-1.5 text-xs text-brand">
                  <Loader2 size={13} className="animate-spin" /> 正在生成报告...
                </span>
              )}
              {!isStreaming && detailLoading && (
                <span className="mr-1 flex items-center gap-1.5 text-xs text-muted">
                  <Loader2 size={13} className="animate-spin" /> 正在加载历史报告...
                </span>
              )}
              <button
                type="button"
                onClick={handleExportMarkdown}
                disabled={!report}
                className="btn-secondary px-2.5 py-1.5 text-xs"
              >
                <Download size={13} /> 导出 Markdown
              </button>
              <button
                type="button"
                onClick={() => void handleCopy()}
                disabled={!report}
                className="btn-secondary px-2.5 py-1.5 text-xs"
              >
                {copied ? <CheckCircle2 size={13} className="text-brand" /> : <Copy size={13} />}
                {copied ? '已复制' : '一键复制'}
              </button>
              <button
                type="button"
                onClick={handleGoInterview}
                disabled={!report || (!reportResumeId && !selectedResumeId) || isStreaming}
                className="inline-flex items-center gap-1.5 rounded-md bg-brand px-3 py-1.5 text-xs font-medium text-white transition-colors hover:bg-brand-hover disabled:cursor-not-allowed disabled:opacity-50"
              >
                <MessageSquareText size={13} /> 去模拟面试
              </button>
            </div>
          </div>
        </div>

        {report && done && !isStreaming && reportSections.length > 0 && (
          <div className="thin-scrollbar flex shrink-0 items-center gap-1.5 overflow-x-auto border-b border-line bg-white px-5 py-2 sm:px-6">
            <span className="shrink-0 text-xs text-faint">章节：</span>
            {reportSections.map((title, idx) => (
              <button
                key={`${title}-${idx}`}
                type="button"
                title={title}
                onClick={() => handleScrollToSection(title, idx)}
                className="max-w-[220px] shrink-0 truncate rounded-md px-2.5 py-1 text-xs text-muted transition-colors hover:bg-canvas hover:text-brand"
              >
                {title}
              </button>
            ))}
          </div>
        )}

        {reportJdText && (
          <div className="shrink-0 border-b border-line bg-white px-5 py-2.5 sm:px-6">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <button
                type="button"
                onClick={() => setJdExpanded((v) => !v)}
                className="flex min-w-0 flex-1 items-center gap-2 text-left text-xs"
              >
                <span className="shrink-0 font-medium text-ink">本次诊断 JD</span>
                {!jdExpanded && (
                  <span className="min-w-0 flex-1 truncate text-muted">
                    {normalizedJdPreview.length > 60
                      ? `${normalizedJdPreview.slice(0, 60)}…`
                      : normalizedJdPreview}
                  </span>
                )}
                {jdExpanded ? (
                  <ChevronUp size={14} className="shrink-0 text-faint" />
                ) : (
                  <ChevronDown size={14} className="shrink-0 text-faint" />
                )}
              </button>
              <div className="flex shrink-0 items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => void handleCopyJd()}
                  className="rounded-md border border-line px-2 py-1 text-[11px] text-muted transition-colors hover:border-brand-border hover:text-brand"
                >
                  {jdCopied ? '已复制' : '复制 JD'}
                </button>
                <button
                  type="button"
                  onClick={handleReuseJd}
                  className="rounded-md border border-brand-border bg-brand-soft/60 px-2 py-1 text-[11px] font-medium text-brand transition-colors hover:bg-brand-soft"
                >
                  复用此 JD
                </button>
              </div>
            </div>
            {jdExpanded && (
              <div className="thin-scrollbar mt-2 max-h-56 overflow-y-auto whitespace-pre-wrap rounded-lg border border-line bg-canvas p-3 text-xs leading-6 text-ink">
                {reportJdText}
              </div>
            )}
          </div>
        )}

        {error && (
          <div className="mx-6 mt-4 flex shrink-0 items-start gap-2 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-xs text-red-700">
            <AlertCircle size={15} className="mt-0.5 shrink-0" />
            <span>{error}</span>
          </div>
        )}

        <div
          ref={reportBodyRef}
          onScroll={syncScrollMetrics}
          className="thin-scrollbar min-h-0 flex-1 overflow-y-auto px-6 py-6 sm:px-8"
        >
          {isStreaming && !report.trim() ? (
            <div>
              <div className="flex items-center gap-2.5 text-sm font-medium text-ink">
                <Loader2 size={16} className="animate-spin text-brand" />
                正在检索岗位高频考点知识库，AI 诊断即将开始...
              </div>
              <p className="mt-2 text-xs text-muted">
                正在匹配目标岗位考点并组装简历上下文，首字输出后将实时流式呈现。
              </p>
              <div className="mt-8 space-y-6 animate-pulse">
                <div className="space-y-3">
                  <div className="h-5 w-1/3 rounded bg-line/80" />
                  <div className="h-3.5 w-full rounded bg-line/50" />
                  <div className="h-3.5 w-11/12 rounded bg-line/50" />
                  <div className="h-3.5 w-4/5 rounded bg-line/50" />
                </div>
                <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                  <div className="space-y-3 rounded-xl border border-line/70 bg-canvas/60 p-4">
                    <div className="h-4 w-1/2 rounded bg-line/70" />
                    <div className="h-3.5 w-full rounded bg-line/50" />
                    <div className="h-3.5 w-5/6 rounded bg-line/50" />
                  </div>
                  <div className="space-y-3 rounded-xl border border-line/70 bg-canvas/60 p-4">
                    <div className="h-4 w-1/2 rounded bg-line/70" />
                    <div className="h-3.5 w-full rounded bg-line/50" />
                    <div className="h-3.5 w-5/6 rounded bg-line/50" />
                  </div>
                </div>
                <div className="space-y-3">
                  <div className="h-5 w-2/5 rounded bg-line/80" />
                  <div className="h-3.5 w-full rounded bg-line/50" />
                  <div className="h-3.5 w-3/4 rounded bg-line/50" />
                </div>
              </div>
            </div>
          ) : report ? (
            <>
              <MarkdownReport content={report} />
              {isStreaming && (
                <span className="mt-1 inline-block h-4 w-1.5 animate-pulse bg-brand align-middle" />
              )}
              {done && !isStreaming && (
                <div className="mt-8 flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4 text-xs text-muted">
                  <span>报告已生成完毕，积分余额已自动刷新。</span>
                  <button
                    type="button"
                    onClick={handleGoInterview}
                    className="font-medium text-brand hover:underline"
                  >
                    满意这份报告？前往「模拟面试」深挖项目 →
                  </button>
                </div>
              )}
            </>
          ) : (
            <div className="flex h-full min-h-[480px] flex-col items-center justify-center text-center">
              <div className="flex h-12 w-12 items-center justify-center rounded-xl border border-line bg-canvas text-faint">
                <FileText size={22} />
              </div>
              <h3 className="mt-4 text-sm font-medium text-ink">
                {detailLoading
                  ? '正在加载历史诊断报告...'
                  : taskId !== null
                    ? `任务 #${taskId} 未生成完整报告（失败任务积分已自动退回）`
                    : '诊断报告将在这里实时呈现'}
              </h3>
              {!detailLoading && taskId === null && (
                <p className="mt-2 max-w-sm text-xs leading-6 text-muted">
                  在左侧选择一份已解析完成的 PDF 简历、目标岗位并粘贴 JD，点击「开始简历诊断」即可获取岗位匹配度、问题定位与 STAR 改写建议。
                </p>
              )}

              <div className="mt-7 flex flex-wrap items-center justify-center gap-2">
                <div className="flex items-center gap-2 rounded-lg border border-line bg-canvas/60 px-3 py-2 text-xs text-muted">
                  <span className="flex h-5 w-5 items-center justify-center rounded-full bg-brand-soft text-[11px] font-semibold text-brand">
                    1
                  </span>
                  上传 PDF
                </div>
                <span className="text-xs text-faint">→</span>
                <div className="flex items-center gap-2 rounded-lg border border-line bg-canvas/60 px-3 py-2 text-xs text-muted">
                  <span className="flex h-5 w-5 items-center justify-center rounded-full bg-brand-soft text-[11px] font-semibold text-brand">
                    2
                  </span>
                  粘贴 JD 诊断
                </div>
                <span className="text-xs text-faint">→</span>
                <div className="flex items-center gap-2 rounded-lg border border-line bg-canvas/60 px-3 py-2 text-xs text-muted">
                  <span className="flex h-5 w-5 items-center justify-center rounded-full bg-brand-soft text-[11px] font-semibold text-brand">
                    3
                  </span>
                  6 轮深挖模拟面试
                </div>
              </div>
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

    {previewResume && (
      <div
        className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4"
        onClick={closePreviewModal}
      >
        <div
          className="flex max-h-[85vh] w-full max-w-4xl flex-col overflow-hidden rounded-xl border border-line bg-white shadow-xl"
          onClick={(e) => e.stopPropagation()}
        >
          <div className="flex shrink-0 items-center justify-between gap-4 border-b border-line bg-canvas/50 px-5 py-3.5">
            <div className="min-w-0">
              <h3 className="truncate text-sm font-semibold text-ink">{previewResume.fileName}</h3>
              <p className="mt-0.5 text-xs text-faint">核对提取后的文本是否完整，或查看原始 PDF 文件</p>
            </div>
            <button
              type="button"
              onClick={closePreviewModal}
              title="关闭预览"
              className="rounded-md p-1.5 text-muted hover:bg-white hover:text-ink"
            >
              <X size={18} />
            </button>
          </div>

          <div className="flex shrink-0 gap-2 border-b border-line px-5 py-2.5">
            <button
              type="button"
              onClick={() => void switchPreviewTab('text')}
              className={`rounded-lg px-3 py-1.5 text-xs font-medium transition-colors ${
                previewTab === 'text' ? 'bg-brand-soft text-brand' : 'text-muted hover:bg-canvas hover:text-ink'
              }`}
            >
              解析文本核对
            </button>
            <button
              type="button"
              onClick={() => void switchPreviewTab('pdf')}
              className={`rounded-lg px-3 py-1.5 text-xs font-medium transition-colors ${
                previewTab === 'pdf' ? 'bg-brand-soft text-brand' : 'text-muted hover:bg-canvas hover:text-ink'
              }`}
            >
              原始 PDF 预览
            </button>
          </div>

          {previewError && (
            <div className="mx-5 mt-3 flex shrink-0 items-start gap-2 rounded-lg border border-red-200 bg-red-50 px-3.5 py-2.5 text-xs text-red-700">
              <AlertCircle size={14} className="mt-0.5 shrink-0" />
              <span>{previewError}</span>
            </div>
          )}

          <div className="min-h-0 flex-1 overflow-hidden">
            {previewTab === 'text' ? (
              <div className="thin-scrollbar h-[62vh] overflow-y-auto p-5">
                {previewLoading ? (
                  <div className="flex items-center justify-center py-16 text-xs text-muted">
                    <Loader2 size={16} className="mr-2 animate-spin" /> 正在加载解析文本...
                  </div>
                ) : previewDetail?.rawText ? (
                  <pre className="whitespace-pre-wrap break-words font-sans text-sm leading-7 text-ink">
                    {previewDetail.rawText}
                  </pre>
                ) : (
                  <p className="py-16 text-center text-xs text-faint">
                    暂无解析文本（简历可能仍在解析中，或 PDF 未提取到有效文字）
                  </p>
                )}
              </div>
            ) : (
              <div className="bg-canvas">
                {pdfLoading ? (
                  <div className="flex h-[62vh] items-center justify-center text-xs text-muted">
                    <Loader2 size={16} className="mr-2 animate-spin" /> 正在加载原始 PDF...
                  </div>
                ) : pdfObjectUrl ? (
                  <iframe src={pdfObjectUrl} title="原始 PDF 预览" className="h-[62vh] w-full border-0 bg-white" />
                ) : (
                  <div className="py-16 text-center text-xs text-faint">PDF 文件暂未加载成功，请重试</div>
                )}
              </div>
            )}
          </div>
        </div>
      </div>
    )}
    </>
  );
}
