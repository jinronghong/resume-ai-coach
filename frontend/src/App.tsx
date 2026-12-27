import type { ReactNode } from 'react';
import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { useAuth } from './context/AuthContext';
import { Navbar } from './components/Navbar';
import LoginPage from './pages/LoginPage';
import WorkspacePage from './pages/WorkspacePage';
import InterviewPage from './pages/InterviewPage';
import WalletPage from './pages/WalletPage';

function ProtectedLayout({ children }: { children: ReactNode }) {
  const { token, ready } = useAuth();
  const location = useLocation();

  if (!ready) {
    return (
      <div className="flex min-h-screen items-center justify-center text-sm text-muted">
        正在加载...
      </div>
    );
  }

  if (!token) {
    return <Navigate to="/login" state={{ from: location.pathname }} replace />;
  }

  return (
    <div className="min-h-screen bg-canvas">
      <Navbar />
      <main className="mx-auto max-w-[1440px] px-4 py-6 sm:px-6">{children}</main>
    </div>
  );
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route
        path="/workspace"
        element={
          <ProtectedLayout>
            <WorkspacePage />
          </ProtectedLayout>
        }
      />
      <Route
        path="/interview"
        element={
          <ProtectedLayout>
            <InterviewPage />
          </ProtectedLayout>
        }
      />
      <Route
        path="/wallet"
        element={
          <ProtectedLayout>
            <WalletPage />
          </ProtectedLayout>
        }
      />
      <Route path="/" element={<Navigate to="/workspace" replace />} />
      <Route path="*" element={<Navigate to="/workspace" replace />} />
    </Routes>
  );
}
