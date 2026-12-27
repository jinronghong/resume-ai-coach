import { useState } from 'react';
import type { FormEvent } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import { Check, Gift, Loader2 } from 'lucide-react';
import { useAuth } from '../context/AuthContext';

export default function LoginPage() {
  const { login, register, token, ready } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [mode, setMode] = useState<'login' | 'register'>('register');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (ready && token) {
    return <Navigate to="/workspace" replace />;
  }

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    const trimmedEmail = email.trim();
    if (!trimmedEmail || !password) {
      setError('请输入邮箱和密码');
      return;
    }
    if (mode === 'register' && password.length < 6) {
      setError('密码长度需在 6-64 个字符之间');
      return;
    }
    setSubmitting(true);
    try {
      if (mode === 'register') {
        await register(trimmedEmail, password);
      } else {
        await login(trimmedEmail, password);
      }
      const from = (location.state as { from?: string } | null)?.from;
      navigate(from && from !== '/login' ? from : '/workspace', { replace: true });
    } catch (err) {
      setError(err instanceof Error ? err.message : '操作失败，请稍后重试');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="flex min-h-screen flex-col bg-canvas lg:flex-row">
      <div className="flex flex-col justify-between border-b border-line bg-white px-8 py-10 lg:w-[46%] lg:border-b-0 lg:border-r lg:px-14 lg:py-14">
        <div className="flex items-center gap-2.5">
          <span className="flex h-8 w-8 items-center justify-center rounded bg-brand text-sm font-bold text-white">
            简
          </span>
          <span className="text-base font-semibold tracking-tight text-ink">简历参谋</span>
        </div>

        <div className="my-12 max-w-md lg:my-0">
          <h1 className="text-3xl font-semibold leading-snug tracking-tight text-ink">
            把简历写进面试官
            <br />
            真正关心的细节里。
          </h1>
          <p className="mt-4 text-sm leading-7 text-muted">
            面向校招与春招场景，结合目标岗位 JD 与岗位知识库逐段诊断简历，再用 3 层追问树进行 6 轮真实压力面试。
          </p>

          <ul className="mt-8 space-y-4 text-sm text-ink">
            <li className="flex items-start gap-3">
              <span className="mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-brand-soft text-brand">
                <Check size={12} strokeWidth={2.5} />
              </span>
              <span>
                <strong className="font-medium">JD 定制诊断</strong>
                <span className="block text-xs text-muted">匹配度拆解、扣分项定位与 STAR 法则逐句改写</span>
              </span>
            </li>
            <li className="flex items-start gap-3">
              <span className="mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-brand-soft text-brand">
                <Check size={12} strokeWidth={2.5} />
              </span>
              <span>
                <strong className="font-medium">6 轮项目深挖面试</strong>
                <span className="block text-xs text-muted">L1 业务落地 → L2 并发边界 → L3 底层原理连环追问</span>
              </span>
            </li>
            <li className="flex items-start gap-3">
              <span className="mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-brand-soft text-brand">
                <Check size={12} strokeWidth={2.5} />
              </span>
              <span>
                <strong className="font-medium">结构化复盘报告</strong>
                <span className="block text-xs text-muted">综合评分、薄弱点清单、参考高分答法与改进计划</span>
              </span>
            </li>
          </ul>
        </div>

        <p className="text-xs text-faint">支持 Java 后端 / AI Agent 方向 · PDF 简历最大 5MB</p>
      </div>

      <div className="flex flex-1 items-center justify-center px-4 py-10 sm:px-8">
        <div className="w-full max-w-[400px]">
          <div className="rounded-lg border border-line bg-white p-7">
            <div className="grid grid-cols-2 rounded-md bg-canvas p-1">
              <button
                type="button"
                onClick={() => {
                  setMode('register');
                  setError(null);
                }}
                className={`rounded py-1.5 text-sm font-medium transition-colors ${
                  mode === 'register' ? 'bg-white text-ink shadow-sm' : 'text-muted hover:text-ink'
                }`}
              >
                注册账号
              </button>
              <button
                type="button"
                onClick={() => {
                  setMode('login');
                  setError(null);
                }}
                className={`rounded py-1.5 text-sm font-medium transition-colors ${
                  mode === 'login' ? 'bg-white text-ink shadow-sm' : 'text-muted hover:text-ink'
                }`}
              >
                已有账号登录
              </button>
            </div>

            {mode === 'register' && (
              <div className="mt-5 flex items-start gap-2.5 rounded-md border border-brand-border bg-brand-soft px-3.5 py-3 text-xs leading-5 text-brand">
                <Gift size={16} className="mt-0.5 shrink-0" />
                <span>
                  <strong className="font-semibold">注册即送 20 积分，免费体验 1 次简历诊断</strong>
                  <span className="mt-0.5 block font-normal opacity-90">
                    无需绑定支付方式，注册成功后立即到账。
                  </span>
                </span>
              </div>
            )}

            <form onSubmit={handleSubmit} className="mt-6 space-y-4">
              <div>
                <label htmlFor="email" className="mb-1.5 block text-xs font-medium text-ink">
                  邮箱
                </label>
                <input
                  id="email"
                  type="email"
                  autoComplete="email"
                  required
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="you@example.com"
                  className="input-field"
                />
              </div>
              <div>
                <label htmlFor="password" className="mb-1.5 block text-xs font-medium text-ink">
                  密码
                </label>
                <input
                  id="password"
                  type="password"
                  autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
                  required
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder={mode === 'register' ? '6-64 位密码' : '请输入密码'}
                  className="input-field"
                />
              </div>

              {error && (
                <div className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-xs text-red-700">
                  {error}
                </div>
              )}

              <button type="submit" disabled={submitting} className="btn-primary w-full py-2.5">
                {submitting && <Loader2 size={15} className="animate-spin" />}
                {mode === 'register' ? '免费注册并领取 20 积分' : '登录账号'}
              </button>
            </form>
          </div>
        </div>
      </div>
    </div>
  );
}
