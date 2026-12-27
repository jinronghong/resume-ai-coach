import { useCallback, useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import {
  Loader2,
  MessageSquareText,
  PlusCircle,
  Send,
  Square,
  Trophy,
} from 'lucide-react';
import {
  PARSE_STATUS_LABELS,
  ROLE_LABELS,
  formatDateTime,
  interviewApi,
  resumeApi,
} from '../lib/api';
import type {
  InterviewChunkPayload,
  InterviewErrorPayload,
  InterviewListItemResponse,
  InterviewMessageItem,
  InterviewReportResponse,
  InterviewSummaryReport,
  ResumeListItemResponse,
  TargetRole,
} from '../lib/api';
import { useSseStream } from '../hooks/useSseStream';
import { useAuth } from '../context/AuthContext';
import { MarkdownReport } from '../components/MarkdownReport';

export default function InterviewPage() {
  const { refreshMe } = useAuth();
  const { isStreaming, start, cancel } = useSseStream();
  const location = useLocation();
  const navigate = useNavigate();

  const [resumes, setResumes] = useState<ResumeListItemResponse[]>([]);
  const [selectedResumeId, setSelectedResumeId] = useState<number | null>(null);
  const [targetRole, setTargetRole] = useState<TargetRole>('Java_Backend');
  const [sessions, setSessions] = useState<InterviewListItemResponse[]>([]);
  const [activeSessionId, setActiveSessionId] = useState<number | null>(null);
  const [reportData, setReportData] = useState<InterviewReportResponse | null>(null);

  const [pendingAnswer, setPendingAnswer] = useState<string | null>(null);
  const [streamingReply, setStreamingReply] = useState('');
  const [answerInput, setAnswerInput] = useState('');
  const [starting, setStarting] = useState(false);
  const [loadingReport, setLoadingReport] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const chatContainerRef = useRef<HTMLDivElement>(null);
  const reportAnchorRef = useRef<HTMLDivElement>(null);
  const sessionSwitchRef = useRef(0);

  const successResumes = resumes.filter((r) => r.parseStatus === 'SUCCESS');
  const selectedSetupResume = successResumes.find((r) => r.id === selectedResumeId) ?? null;

  const loadReport = useCallback(async (sessionId: number) => {
    const data = await interviewApi.report(sessionId);
    setReportData(data);
    return data;
  }, []);

  const loadSessions = useCallback(async () => {
    const list = await interviewApi.list();
    setSessions(list);
    return list;
  }, []);

  useEffect(() => {
    let cancelled = false;
    const preset = location.state as { resumeId?: number; targetRole?: string } | null;

    async function init() {
      try {
        const [rList, sList] = await Promise.all([resumeApi.list(), interviewApi.list()]);
        if (cancelled) return;
        setResumes(rList);
        setSessions(sList);

        const presetResume =
          preset?.resumeId != null
            ? rList.find((r) => r.id === preset.resumeId && r.parseStatus === 'SUCCESS')
            : undefined;
        const okResume = presetResume ?? rList.find((r) => r.parseStatus === 'SUCCESS');
        if (okResume) setSelectedResumeId(okResume.id);
        if (preset?.targetRole === 'Java_Backend' || preset?.targetRole === 'AI_Agent') {
          setTargetRole(preset.targetRole);
        }

        // 从诊断报告「去模拟面试」跳入时，预选简历与岗位并停留在新面试准备态
        if (sList.length > 0 && !presetResume) {
          const first = sList[0];
          setActiveSessionId(first.id);
          setLoadingReport(true);
          try {
            const detail = await interviewApi.report(first.id);
            if (!cancelled) setReportData(detail);
          } finally {
            if (!cancelled) setLoadingReport(false);
          }
        }
      } catch (err) {
        if (!cancelled) setError(err instanceof Error ? err.message : '加载面试数据失败');
      }
    }
    void init();
  }, [location.state]);

  useEffect(() => {
    if (!loadingReport) {
      const el = chatContainerRef.current;
      if (el && !isStreaming) {
        el.scrollTop = el.scrollHeight;
      } else if (el && isStreaming && streamingReply) {
        el.scrollTop = el.scrollHeight;
      }
    }
  }, [activeSessionId, reportData?.messages.length, isStreaming, loadingReport, streamingReply]);

  const handleSelectSession = async (sessionId: number) => {
    if (isStreaming || sessionId === activeSessionId) return;
    const switchId = ++sessionSwitchRef.current;
    setActiveSessionId(sessionId);
    setError(null);
    setPendingAnswer(null);
    setStreamingReply('');
    setLoadingReport(true);
    try {
      await loadReport(sessionId);
      if (sessionSwitchRef.current !== switchId) return;
    } catch (err) {
      if (!cancelledCheck(switchId)) {
        setError(err instanceof Error ? err.message : '加载会话记录失败');
      }
    } finally {
      if (!cancelledCheck(switchId)) setLoadingReport(false);
    }
  };

  const cancelledCheck = (switchId: number) => sessionSwitchRef.current !== switchId;

  const handleStart = async () => {
    if (!selectedSetupResume || starting || isStreaming) return;
    setError(null);
    setStarting(true);
    try {
      const res = await interviewApi.start(selectedSetupResume.id, targetRole);
      await loadSessions();
      setActiveSessionId(res.sessionId);
      setPendingAnswer(null);
      setStreamingReply('');
      await loadReport(res.sessionId);
      void refreshMe();
    } catch (err) {
      setError(err instanceof Error ? err.message : '开启模拟面试失败');
    } finally {
      setStarting(false);
    }
  };

  const handleReply = async (e?: FormEvent) => {
    e?.preventDefault();
    if (!reportData || !activeSessionId) return;
    const answer = answerInput.trim();
    if (!answer || isStreaming || reportData.status !== 'ACTIVE') return;

    setError(null);
    setAnswerInput('');
    setPendingAnswer(answer);
    setStreamingReply('');

    try {
      await start({
        url: `/api/interviews/${activeSessionId}/reply`,
        body: { answer },
        onEvent: (event, data) => {
          if (event === 'chunk') {
            const payload = data as InterviewChunkPayload;
            setStreamingReply((prev) => prev + (payload.content ?? ''));
          } else if (event === 'error') {
            const payload = data as InterviewErrorPayload;
            setError(payload?.message || '面试官回复生成失败，请重新提交回答');
          }
        },
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : '面试流式连接中断，请刷新后重试');
    } finally {
      try {
        const [fresh] = await Promise.all([
          interviewApi.report(activeSessionId),
          loadSessions(),
        ]);
        setReportData(fresh);
      } catch {
        // 同步失败时保留当前已渲染内容
      }
      setPendingAnswer(null);
      setStreamingReply('');
      void refreshMe();
    }
  };

  const scrollToReport = () => {
    const container = chatContainerRef.current;
    const anchor = reportAnchorRef.current;
    if (!container || !anchor) return;
    container.scrollTo({
      top:
        container.scrollTop +
        anchor.getBoundingClientRect().top -
        container.getBoundingClientRect().top -
        16,
      behavior: 'smooth',
    });
  };

  const currentRound = reportData?.currentRound ?? 0;
  const maxRounds = reportData?.maxRounds ?? 6;
  const isFinished = reportData?.status === 'FINISHED';
  const summary = reportData?.summaryReport;
  const headerRoleLabel = reportData
    ? ROLE_LABELS[sessions.find((s) => s.id === activeSessionId)?.targetRole || ''] || '模拟面试'
    : ROLE_LABELS[targetRole] || '模拟面试';

  return (
    <div className="grid grid-cols-1 items-start gap-5 lg:h-[calc(100vh-96px)] lg:grid-cols-[320px_minmax(0,1fr)] lg:items-stretch lg:overflow-hidden">
      <div className="thin-scrollbar space-y-4 lg:h-full lg:overflow-y-auto lg:pr-1">
        <section className="card-panel space-y-4 overflow-hidden p-5">
          <div className="-mx-5 -mt-5 mb-4 flex items-center justify-between border-b border-line bg-canvas/50 px-5 py-3.5">
            <h2 className="text-sm font-semibold text-ink">开启新面试</h2>
            <span className="rounded bg-amber-50 px-2 py-0.5 text-[11px] font-medium text-amber-700">
              消耗 50 积分
            </span>
          </div>

          <div>
            <label htmlFor="interview-resume" className="mb-1.5 block text-xs font-medium text-ink">
              选择已解析简历
            </label>
            {resumes.length === 0 ? (
              <p className="rounded-md bg-canvas px-3 py-2 text-xs text-muted">
                尚未上传简历，请先到「简历诊断」页面上传 PDF。
              </p>
            ) : (
              <select
                id="interview-resume"
                value={selectedResumeId ?? ''}
                onChange={(e) => setSelectedResumeId(Number(e.target.value))}
                className="input-field"
                disabled={starting || isStreaming}
              >
                {resumes.map((r) => (
                  <option key={r.id} value={r.id} disabled={r.parseStatus !== 'SUCCESS'}>
                    {r.fileName}（{PARSE_STATUS_LABELS[r.parseStatus] || r.parseStatus}）
                  </option>
                ))}
              </select>
            )}
          </div>

          <div>
            <label className="mb-1.5 block text-xs font-medium text-ink">面试岗位方向</label>
            <div className="grid grid-cols-2 gap-2">
              {(Object.keys(ROLE_LABELS) as TargetRole[]).map((role) => (
                <button
                  key={role}
                  type="button"
                  onClick={() => setTargetRole(role)}
                  disabled={starting || isStreaming}
                  className={`rounded-lg border px-2 py-2 text-xs font-medium transition-colors ${
                    targetRole === role
                      ? 'border-brand bg-brand-soft text-brand'
                      : 'border-line text-muted hover:text-ink'
                  }`}
                >
                  {ROLE_LABELS[role]}
                </button>
              ))}
            </div>
          </div>

          <p className="rounded-lg bg-canvas px-3 py-2.5 text-xs leading-5 text-muted">
            开启时一次性扣除 <strong className="text-ink">50 积分</strong>，包含 6 轮项目深挖与复盘报告；后续答题不再额外扣费。
          </p>

          <button
            type="button"
            onClick={() => void handleStart()}
            disabled={!selectedSetupResume || starting || isStreaming}
            className="btn-primary w-full py-2.5"
          >
            {starting ? <Loader2 size={15} className="animate-spin" /> : <PlusCircle size={15} />}
            {starting ? '正在生成追问树与开场题...' : '开启 6 轮模拟面试'}
          </button>
          {starting && (
            <p className="text-center text-[11px] text-faint">
              首次需生成 3 层追问树，约需 15-40 秒，请稍候
            </p>
          )}
        </section>

        <section className="card-panel overflow-hidden p-5">
          <div className="-mx-5 -mt-5 mb-3 flex items-center justify-between border-b border-line bg-canvas/50 px-5 py-3.5 text-xs">
            <span className="text-sm font-semibold text-ink">历史面试记录</span>
            <span className="text-faint">{sessions.length} 场</span>
          </div>
          {sessions.length === 0 ? (
            <p className="py-3 text-center text-xs text-faint">暂无面试记录</p>
          ) : (
            <ul className="space-y-1.5">
              {sessions.map((s) => {
                const active = s.id === activeSessionId;
                return (
                  <li key={s.id}>
                    <button
                      type="button"
                      disabled={isStreaming}
                      onClick={() => void handleSelectSession(s.id)}
                      className={`w-full rounded-lg border px-3 py-2.5 text-left transition-colors disabled:opacity-60 ${
                        active
                          ? 'border-brand-border bg-brand-soft/70'
                          : 'border-transparent bg-canvas hover:bg-canvas/60'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="truncate text-xs font-medium text-ink">
                          {ROLE_LABELS[s.targetRole] || s.targetRole}
                        </span>
                        <span
                          className={`shrink-0 text-[11px] ${
                            s.status === 'FINISHED' ? 'text-brand' : 'text-amber-600'
                          }`}
                        >
                          {s.status === 'FINISHED' ? '已完成' : `第 ${Math.min(s.currentRound, s.maxRounds)}/${s.maxRounds} 轮`}
                        </span>
                      </div>
                      <div className="mt-1 text-[11px] text-faint">{formatDateTime(s.createdAt)}</div>
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </section>
      </div>

      <section className="card-panel flex min-h-[680px] flex-col overflow-hidden lg:h-full lg:min-h-0">
        <div className="shrink-0 border-b border-line bg-canvas/50 px-6 py-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-3">
              <h1 className="text-base font-semibold text-ink">{headerRoleLabel}</h1>
              {reportData ? (
                <span
                  className={`rounded px-2 py-0.5 text-xs font-medium ${
                    isFinished ? 'bg-brand-soft text-brand' : 'bg-amber-50 text-amber-700'
                  }`}
                >
                  {isFinished ? '面试已结束' : '进行中'}
                </span>
              ) : (
                <span className="rounded bg-canvas px-2 py-0.5 text-xs text-faint">准备就绪</span>
              )}
              <span className="text-xs text-muted">
                {reportData ? `第 ${Math.min(currentRound, maxRounds)}/${maxRounds} 轮` : `共 ${maxRounds} 轮`}
              </span>
            </div>
            <button
              type="button"
              onClick={scrollToReport}
              disabled={!reportData || !isFinished}
              title={isFinished ? '跳转到复盘报告' : '完成 6 轮面试后自动生成复盘报告'}
              className="btn-secondary px-3 py-1 text-xs"
            >
              <Trophy size={13} className="text-brand" /> 查看复盘报告
              {isFinished && typeof summary?.overallScore === 'number' && `（${summary.overallScore} 分）`}
            </button>
          </div>

          <div className="mt-3 flex items-center gap-1.5">
            {Array.from({ length: maxRounds }, (_, i) => i + 1).map((step) => {
              const filled = !!reportData && (isFinished || step <= currentRound);
              return (
                <div
                  key={step}
                  className={`h-1.5 flex-1 rounded-full ${filled ? 'bg-brand' : 'bg-line'}`}
                  title={`第 ${step} 轮`}
                />
              );
            })}
          </div>
        </div>

        {error && (
          <div className="mx-6 mt-4 shrink-0 rounded-lg border border-red-200 bg-red-50 px-4 py-2.5 text-xs text-red-700">
            {error}
          </div>
        )}

        <div ref={chatContainerRef} className="thin-scrollbar min-h-0 flex-1 overflow-y-auto">
          {!reportData ? (
            <div className="flex min-h-full flex-col items-center justify-center px-6 py-16 text-center">
              <div className="flex h-12 w-12 items-center justify-center rounded-xl border border-line bg-canvas text-faint">
                {starting ? <Loader2 size={22} className="animate-spin text-brand" /> : <MessageSquareText size={22} />}
              </div>
              <h3 className="mt-4 text-sm font-medium text-ink">
                {starting ? '面试官正在研读你的简历并设计追问树...' : '准备好接受 6 轮项目深挖了吗？'}
              </h3>
              <p className="mt-2 max-w-md text-xs leading-6 text-muted">
                {presetHintText(location.state, selectedSetupResume, targetRole)}
              </p>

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

              {resumes.length === 0 && !starting && (
                <button
                  type="button"
                  onClick={() => navigate('/workspace')}
                  className="btn-secondary mt-5 px-3 py-1.5 text-xs"
                >
                  前往简历诊断上传 PDF
                </button>
              )}
            </div>
          ) : loadingReport ? (
            <div className="flex h-full items-center justify-center py-20 text-xs text-muted">
              <Loader2 size={16} className="mr-2 animate-spin" /> 正在加载面试记录...
            </div>
          ) : (
            <div className="space-y-5 px-6 py-6 sm:px-8">
              {reportData.messages.map((m: InterviewMessageItem, idx: number) => (
                <MessageBubble key={`${m.createdAt}-${idx}`} message={m} />
              ))}

              {pendingAnswer && (
                <MessageBubble
                  message={{
                    role: 'CANDIDATE',
                    content: pendingAnswer,
                    roundNo: currentRound,
                    createdAt: '',
                  }}
                />
              )}

              {(isStreaming || streamingReply) && (
                <div className="max-w-[88%] rounded-lg rounded-tl-none border border-line bg-white px-4 py-3.5 shadow-[0_1px_2px_rgba(0,0,0,0.02)]">
                  <div className="mb-2 flex items-center gap-2 text-xs font-medium text-brand">
                    面试官 · 第 {currentRound} 轮点评
                    {isStreaming && <Loader2 size={12} className="animate-spin" />}
                  </div>
                  {streamingReply ? (
                    <MarkdownReport content={streamingReply} />
                  ) : (
                    <span className="text-xs text-faint">正在组织点评与追问...</span>
                  )}
                </div>
              )}

              {isFinished && (
                <div ref={reportAnchorRef} className="border-t border-line pt-6">
                  <h2 className="mb-4 flex items-center gap-2 text-base font-semibold text-ink">
                    <Trophy size={16} className="text-brand" /> 本场面试复盘报告
                  </h2>
                  <DebriefReport report={summary ?? null} />
                </div>
              )}
            </div>
          )}
        </div>

        {reportData &&
          (isFinished ? (
            <div className="flex shrink-0 flex-wrap items-center justify-between gap-2 border-t border-line bg-canvas/50 px-6 py-3 text-xs text-muted">
              <span>本场 6 轮模拟面试已完成，可在上方查看复盘报告。</span>
              <span>点击左侧「开启 6 轮模拟面试」可开始新一场。</span>
            </div>
          ) : (
            <form onSubmit={handleReply} className="shrink-0 border-t border-line bg-white p-4">
              <div className="flex items-end gap-3">
                <textarea
                  rows={3}
                  maxLength={10000}
                  value={answerInput}
                  onChange={(e) => setAnswerInput(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' && !e.shiftKey) {
                      e.preventDefault();
                      void handleReply();
                    }
                  }}
                  disabled={isStreaming}
                  placeholder="输入你的回答（尽量结合项目真实数据、技术选型原因与异常兜底细节）... Enter 发送，Shift+Enter 换行"
                  className="input-field resize-none leading-relaxed"
                />
                {isStreaming ? (
                  <button
                    type="button"
                    onClick={cancel}
                    className="btn-secondary shrink-0 px-4 py-2.5"
                  >
                    <Square size={13} /> 停止
                  </button>
                ) : (
                  <button
                    type="submit"
                    disabled={!answerInput.trim()}
                    className="btn-primary shrink-0 px-5 py-2.5"
                  >
                    <Send size={14} /> 发送
                  </button>
                )}
              </div>
            </form>
          ))}
      </section>
    </div>
  );
}

function presetHintText(
  state: unknown,
  selectedSetupResume: ResumeListItemResponse | null,
  targetRole: TargetRole,
): string {
  const preset = state as { resumeId?: number } | null;
  if (preset?.resumeId != null && selectedSetupResume) {
    return `已为你预选简历「${selectedSetupResume.fileName}」与「${ROLE_LABELS[targetRole]}」，点击左侧「开启 6 轮模拟面试」即可开始。`;
  }
  return '在左侧选择一份解析完成的简历并开启面试。面试官将围绕核心项目连续追问 6 轮，结束后自动生成评分与高分参考答法。';
}

function MessageBubble({ message }: { message: InterviewMessageItem }) {
  const isInterviewer = message.role === 'INTERVIEWER';
  if (isInterviewer) {
    return (
      <div className="max-w-[88%] rounded-lg rounded-tl-none border border-line bg-white px-4 py-3.5 shadow-[0_1px_2px_rgba(0,0,0,0.02)]">
        <div className="mb-2 text-xs font-medium text-brand">面试官 · 第 {message.roundNo} 轮</div>
        <MarkdownReport content={message.content} />
      </div>
    );
  }
  return (
    <div className="ml-auto max-w-[85%] rounded-lg rounded-tr-none border border-brand-border bg-brand-soft/60 px-4 py-3.5">
      <div className="mb-1.5 text-right text-xs font-medium text-brand">我的回答 · 第 {message.roundNo} 轮</div>
      <div className="whitespace-pre-wrap text-sm leading-7 text-ink">{message.content}</div>
    </div>
  );
}

function DebriefReport({ report }: { report: InterviewSummaryReport | null }) {
  if (!report) {
    return <p className="text-sm text-muted">复盘报告数据为空，请稍后在历史记录中重新查看。</p>;
  }

  const strengths = Array.isArray(report.strengths) ? report.strengths : [];
  const weaknesses = Array.isArray(report.weaknesses) ? report.weaknesses : [];
  const suggestions = Array.isArray(report.suggestions) ? report.suggestions : [];
  const referenceAnswers = Array.isArray(report.referenceAnswers) ? report.referenceAnswers : [];
  const hasStructured =
    strengths.length > 0 ||
    weaknesses.length > 0 ||
    suggestions.length > 0 ||
    referenceAnswers.length > 0;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center gap-5 rounded-xl border border-line bg-canvas p-5">
        <div>
          <div className="text-xs text-muted">综合评分</div>
          <div className="mt-1 text-4xl font-semibold text-brand">
            {typeof report.overallScore === 'number' ? report.overallScore : '-'}
            <span className="ml-1 text-sm font-normal text-faint">/ 100</span>
          </div>
        </div>
        {report.summary && (
          <p className="max-w-2xl flex-1 border-l border-line pl-5 text-xs leading-6 text-muted">
            {report.summary}
          </p>
        )}
      </div>

      {!hasStructured && !report.summary && (
        <p className="text-sm text-muted">暂未获取到结构化复盘字段。</p>
      )}

      {strengths.length > 0 && (
        <section>
          <h3 className="text-sm font-semibold text-ink">表现亮点</h3>
          <ul className="mt-2.5 space-y-2">
            {strengths.map((item, i) => (
              <li key={i} className="rounded-lg border border-line bg-white px-4 py-2.5 text-sm leading-6 text-ink">
                {item}
              </li>
            ))}
          </ul>
        </section>
      )}

      {weaknesses.length > 0 && (
        <section>
          <h3 className="text-sm font-semibold text-ink">薄弱点清单</h3>
          <ul className="mt-2.5 space-y-2">
            {weaknesses.map((item, i) => (
              <li
                key={i}
                className="rounded-lg border border-amber-200 bg-amber-50/60 px-4 py-2.5 text-sm leading-6 text-ink"
              >
                {item}
              </li>
            ))}
          </ul>
        </section>
      )}

      {referenceAnswers.length > 0 && (
        <section>
          <h3 className="text-sm font-semibold text-ink">参考高分答法</h3>
          <div className="mt-2.5 space-y-3">
            {referenceAnswers.map((item, i) => (
              <div key={i} className="rounded-lg border border-line bg-white p-4">
                <div className="text-xs font-semibold text-brand">考点 {i + 1}：{item.topic}</div>
                <p className="mt-2 whitespace-pre-wrap text-sm leading-7 text-ink">{item.answer}</p>
              </div>
            ))}
          </div>
        </section>
      )}

      {suggestions.length > 0 && (
        <section>
          <h3 className="text-sm font-semibold text-ink">2 周改进建议</h3>
          <ol className="mt-2.5 list-decimal space-y-2 pl-5 text-sm leading-7 text-ink">
            {suggestions.map((item, i) => (
              <li key={i}>{item}</li>
            ))}
          </ol>
        </section>
      )}
    </div>
  );
}
