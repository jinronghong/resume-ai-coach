import { NavLink, useNavigate } from 'react-router-dom';
import { Coins, FileText, MessageSquareText, Wallet, Plus } from 'lucide-react';
import { useAuth } from '../context/AuthContext';

const navItems = [
  { to: '/workspace', label: '简历诊断', icon: FileText },
  { to: '/interview', label: '模拟面试', icon: MessageSquareText },
  { to: '/wallet', label: '积分钱包', icon: Wallet },
];

export function Navbar() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = () => {
    logout();
    navigate('/login', { replace: true });
  };

  return (
    <header className="sticky top-0 z-30 border-b border-line bg-white">
      <div className="mx-auto flex h-14 max-w-[1440px] items-center justify-between gap-4 px-4 sm:px-6">
        <div className="flex items-center gap-7">
          <button
            type="button"
            onClick={() => navigate('/workspace')}
            className="flex items-center gap-2.5 text-left focus:outline-none"
          >
            <span className="flex h-7 w-7 items-center justify-center rounded bg-brand text-xs font-bold text-white">
              简
            </span>
            <span className="text-[15px] font-semibold tracking-tight text-ink">简历参谋</span>
          </button>

          <nav className="flex items-center gap-1">
            {navItems.map((item) => {
              const Icon = item.icon;
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  className={({ isActive }) =>
                    `flex items-center gap-1.5 rounded-md px-3 py-1.5 text-sm transition-colors ${
                      isActive
                        ? 'bg-brand-soft font-medium text-brand'
                        : 'text-muted hover:bg-canvas hover:text-ink'
                    }`
                  }
                >
                  <Icon size={15} strokeWidth={1.8} />
                  {item.label}
                </NavLink>
              );
            })}
          </nav>
        </div>

        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={() => navigate('/wallet')}
            title="查看积分钱包"
            className="flex items-center gap-2 rounded-md border border-line bg-canvas px-2.5 py-1 text-xs text-ink hover:border-brand-border"
          >
            <Coins size={14} className="text-brand" />
            <span>
              可用 <strong className="font-semibold text-ink">{user?.balanceCredits ?? '-'}</strong> 积分
            </span>
            {user && user.frozenCredits > 0 && (
              <span className="text-faint">（冻结 {user.frozenCredits}）</span>
            )}
            <span
              role="button"
              tabIndex={0}
              onClick={(e) => {
                e.stopPropagation();
                navigate('/wallet');
              }}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.stopPropagation();
                  navigate('/wallet');
                }
              }}
              className="ml-0.5 flex items-center gap-0.5 rounded bg-brand px-1.5 py-0.5 text-[11px] font-medium text-white hover:bg-brand-hover"
            >
              <Plus size={11} /> 充值
            </span>
          </button>

          {user && (
            <span className="hidden max-w-[180px] truncate text-xs text-muted md:inline" title={user.email}>
              {user.email}
            </span>
          )}
          <button
            type="button"
            onClick={handleLogout}
            className="rounded-md px-2 py-1 text-xs text-muted hover:bg-canvas hover:text-ink"
          >
            退出
          </button>
        </div>
      </div>
    </header>
  );
}
