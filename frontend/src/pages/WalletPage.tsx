import { useCallback, useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { CheckCircle2, Coins, Loader2, Lock, RefreshCw, Ticket } from 'lucide-react';
import { formatDateTime, walletApi } from '../lib/api';
import type { WalletSummaryResponse } from '../lib/api';
import { useAuth } from '../context/AuthContext';

const BIZ_TYPE_META: Record<string, { label: string; tone: string }> = {
  REGISTER_BONUS: { label: '注册赠送', tone: 'bg-brand-soft text-brand' },
  RECHARGE: { label: '卡密充值', tone: 'bg-blue-50 text-blue-700' },
  FREEZE: { label: '预扣冻结', tone: 'bg-amber-50 text-amber-700' },
  SETTLE: { label: '消费结算', tone: 'bg-slate-100 text-slate-700' },
  REFUND: { label: '失败退款', tone: 'bg-emerald-50 text-emerald-700' },
};

const PACKAGES = [
  {
    id: 'starter',
    name: '春招冲刺包',
    price: '¥9.9',
    credits: 100,
    desc: '可做 2 次深度诊断 + 1 场模拟面试，或完整体验 2 场模拟面试。',
    featured: false,
  },
  {
    id: 'pro',
    name: '全套护航包',
    price: '¥19.9',
    credits: 260,
    desc: '约可支持 5 场模拟面试，适合春招 / 秋招密集刷面与反复复盘。',
    featured: true,
  },
];

export default function WalletPage() {
  const { refreshMe } = useAuth();
  const [summary, setSummary] = useState<WalletSummaryResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [code, setCode] = useState('');
  const [redeeming, setRedeeming] = useState(false);
  const [redeemMsg, setRedeemMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);
  const codeInputRef = useRef<HTMLInputElement>(null);
  const redeemSectionRef = useRef<HTMLDivElement>(null);

  const loadSummary = useCallback(async () => {
    try {
      setError(null);
      const data = await walletApi.summary();
      setSummary(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : '获取钱包信息失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadSummary();
  }, [loadSummary]);

  const focusRedeem = () => {
    redeemSectionRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    window.setTimeout(() => codeInputRef.current?.focus(), 300);
  };

  const handleRedeem = async (e: FormEvent) => {
    e.preventDefault();
    const trimmed = code.trim();
    if (!trimmed) {
      setRedeemMsg({ type: 'error', text: '请输入卡密后再核销' });
      codeInputRef.current?.focus();
      return;
    }
    setRedeeming(true);
    setRedeemMsg(null);
    try {
      const res = await walletApi.redeem(trimmed);
      setRedeemMsg({
        type: 'success',
        text: `核销成功，+${res.addedCredits} 积分已到账，当前可用余额 ${res.balanceCredits} 积分。`,
      });
      setCode('');
      await Promise.all([loadSummary(), refreshMe()]);
    } catch (err) {
      setRedeemMsg({
        type: 'error',
        text: err instanceof Error ? err.message : '卡密核销失败，请稍后重试',
      });
    } finally {
      setRedeeming(false);
    }
  };

  return (
    <div className="mx-auto max-w-5xl space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold tracking-tight text-ink">积分钱包</h1>
          <p className="mt-1 text-xs text-muted">积分用于简历诊断（20 积分/次）与模拟面试（50 积分/场）。</p>
        </div>
        <button
          type="button"
          onClick={() => void loadSummary()}
          disabled={loading}
          className="btn-secondary px-3 py-1.5 text-xs"
        >
          <RefreshCw size={13} className={loading ? 'animate-spin' : ''} /> 刷新余额
        </button>
      </div>

      {error && (
        <div className="rounded-md border border-red-200 bg-red-50 px-4 py-3 text-xs text-red-700">
          {error}
        </div>
      )}

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <div className="card-panel flex items-start justify-between p-6">
          <div>
            <div className="flex items-center gap-1.5 text-xs text-muted">
              <Coins size={14} className="text-brand" /> 可用积分
            </div>
            <div className="mt-3 text-4xl font-semibold tracking-tight text-ink">
              {summary ? summary.balanceCredits : '-'}
            </div>
            <p className="mt-2 text-xs text-faint">可直接用于发起新诊断或开启模拟面试</p>
          </div>
        </div>

        <div className="card-panel flex items-start justify-between p-6">
          <div>
            <div className="flex items-center gap-1.5 text-xs text-muted">
              <Lock size={13} /> 冻结中积分
            </div>
            <div className="mt-3 text-4xl font-semibold tracking-tight text-ink">
              {summary ? summary.frozenCredits : '-'}
            </div>
            <p className="mt-2 text-xs text-faint">进行中的任务预扣，完成后结算或自动退回</p>
          </div>
        </div>
      </div>

      <section>
        <div className="mb-3 flex items-baseline justify-between">
          <h2 className="text-sm font-semibold text-ink">选择积分套餐</h2>
          <span className="text-xs text-faint">目前通过官方卡密兑换码充值，自动秒级到账</span>
        </div>
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          {PACKAGES.map((pkg) => (
            <div
              key={pkg.id}
              className={`rounded-lg bg-white p-6 ${
                pkg.featured ? 'border-2 border-brand' : 'border border-line'
              }`}
            >
              <div className="flex items-center justify-between">
                <h3 className="text-base font-semibold text-ink">{pkg.name}</h3>
                {pkg.featured && (
                  <span className="rounded bg-brand-soft px-2 py-0.5 text-[11px] font-medium text-brand">
                    密集面试推荐
                  </span>
                )}
              </div>
              <div className="mt-4 flex items-baseline gap-2">
                <span className="text-3xl font-semibold tracking-tight text-ink">{pkg.price}</span>
                <span className="text-sm text-muted">/ 到账 {pkg.credits} 积分</span>
              </div>
              <p className="mt-3 min-h-[40px] text-xs leading-6 text-muted">{pkg.desc}</p>
              <button
                type="button"
                onClick={focusRedeem}
                className={`mt-4 w-full ${pkg.featured ? 'btn-primary' : 'btn-secondary'}`}
              >
                使用兑换码充值
              </button>
            </div>
          ))}
        </div>
      </section>

      <section ref={redeemSectionRef} className="card-panel p-6">
        <div className="flex items-center gap-2">
          <Ticket size={17} className="text-brand" />
          <h2 className="text-sm font-semibold text-ink">卡密核销</h2>
        </div>
        <p className="mt-1.5 text-xs text-muted">
          在官方渠道购买 ¥9.9 / ¥19.9 积分兑换码后，粘贴至下方输入框即可核销入账。
        </p>
        <form onSubmit={handleRedeem} className="mt-4 flex flex-col gap-3 sm:flex-row">
          <input
            ref={codeInputRef}
            type="text"
            maxLength={64}
            value={code}
            onChange={(e) => setCode(e.target.value)}
            placeholder="请输入卡密（不区分大小写，粘贴后自动去除首尾空格）"
            className="input-field font-mono sm:max-w-md"
          />
          <button type="submit" disabled={redeeming} className="btn-primary px-6">
            {redeeming && <Loader2 size={14} className="animate-spin" />}
            立即核销
          </button>
        </form>
        {redeemMsg && (
          <div
            className={`mt-3 flex items-center gap-2 rounded-md px-3.5 py-2.5 text-xs ${
              redeemMsg.type === 'success'
                ? 'border border-brand-border bg-brand-soft text-brand'
                : 'border border-red-200 bg-red-50 text-red-700'
            }`}
          >
            {redeemMsg.type === 'success' && <CheckCircle2 size={14} />}
            {redeemMsg.text}
          </div>
        )}
      </section>

      <section className="card-panel overflow-hidden">
        <div className="flex items-center justify-between border-b border-line px-6 py-4">
          <h2 className="text-sm font-semibold text-ink">积分流水明细</h2>
          <span className="text-xs text-faint">显示最近 20 条记录</span>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead>
              <tr className="bg-canvas text-muted">
                <th className="px-6 py-3 font-medium">时间</th>
                <th className="px-4 py-3 font-medium">类型</th>
                <th className="px-4 py-3 font-medium text-right">积分变动</th>
                <th className="px-4 py-3 font-medium text-right">变动后可用</th>
                <th className="px-6 py-3 font-medium">关联单号</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {!summary || summary.ledgers.length === 0 ? (
                <tr>
                  <td colSpan={5} className="px-6 py-10 text-center text-faint">
                    {loading ? '正在加载流水...' : '暂无积分流水记录'}
                  </td>
                </tr>
              ) : (
                summary.ledgers.map((item) => {
                  const meta = BIZ_TYPE_META[item.bizType] ?? {
                    label: item.bizType,
                    tone: 'bg-slate-100 text-slate-700',
                  };
                  return (
                    <tr key={item.id} className="hover:bg-canvas/60">
                      <td className="whitespace-nowrap px-6 py-3 text-muted">
                        {formatDateTime(item.createdAt)}
                      </td>
                      <td className="px-4 py-3">
                        <span className={`rounded px-2 py-0.5 text-[11px] font-medium ${meta.tone}`}>
                          {meta.label}
                        </span>
                      </td>
                      <td
                        className={`px-4 py-3 text-right font-semibold ${
                          item.deltaCredits > 0
                            ? 'text-brand'
                            : item.deltaCredits < 0
                              ? 'text-ink'
                              : 'text-faint'
                        }`}
                      >
                        {item.deltaCredits > 0 ? `+${item.deltaCredits}` : item.deltaCredits}
                      </td>
                      <td className="px-4 py-3 text-right text-ink">{item.balanceAfter}</td>
                      <td
                        className="max-w-[220px] truncate px-6 py-3 font-mono text-[11px] text-faint"
                        title={item.bizId}
                      >
                        {item.bizId}
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
