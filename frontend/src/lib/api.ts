import axios, { AxiosError } from 'axios';

export const TOKEN_STORAGE_KEY = 'resume_coach_token';

export interface Result<T> {
  code: number;
  message: string;
  data: T;
}

export interface UserMeResponse {
  id: number;
  email: string;
  balanceCredits: number;
  frozenCredits: number;
}

export interface TokenResponse {
  token: string;
}

export type ParseStatus = 'PENDING' | 'PARSING' | 'SUCCESS' | 'FAILED';

export interface ResumeDetailResponse {
  id: number;
  fileName: string;
  parseStatus: string;
  structuredJson: unknown;
  rawText: string | null;
  createdAt: string;
}

export interface ResumeListItemResponse {
  id: number;
  fileName: string;
  parseStatus: string;
  createdAt: string;
}

export type TargetRole = string;

export interface PresetRole {
  value: string;
  label: string;
  hasKb?: boolean;
}

export const PRESET_ROLES: PresetRole[] = [
  { value: 'Java_Backend', label: 'Java 后端开发', hasKb: true },
  { value: 'AI_Agent', label: 'AI / 大模型应用', hasKb: true },
  { value: 'Frontend', label: '前端开发' },
  { value: 'Product_Manager', label: '产品经理' },
  { value: 'Data_Analyst', label: '数据分析' },
  { value: 'Operations', label: '运营 / 市场' },
];

export interface StartInterviewResponse {
  sessionId: number;
  openingQuestion: string;
  currentRound: number;
  maxRounds: number;
  costCredits: number;
  matchLevel?: 'HIGH' | 'MEDIUM' | 'LOW' | null;
  matchNote?: string | null;
}

export interface InterviewListItemResponse {
  id: number;
  resumeId: number;
  targetRole: string;
  currentRound: number;
  maxRounds: number;
  status: string;
  costCredits: number;
  createdAt: string;
  resumeFileName: string | null;
  overallScore: number | null;
}

export interface InterviewMessageItem {
  role: string;
  content: string;
  roundNo: number;
  createdAt: string;
}

export interface InterviewSummaryReport {
  overallScore?: number | null;
  fallback?: boolean;
  strengths?: string[];
  weaknesses?: string[];
  referenceAnswers?: Array<{ topic: string; answer: string }>;
  suggestions?: string[];
  summary?: string;
  [key: string]: unknown;
}

export interface CurrentTopicInfo {
  topicIndex: number;
  totalTopics: number;
  projectName: string;
  levelLabel: string;
  keyPoints: string[];
}

export interface InterviewReportResponse {
  sessionId: number;
  status: string;
  currentRound: number;
  maxRounds: number;
  summaryReport: InterviewSummaryReport | null;
  messages: InterviewMessageItem[];
  targetRole: string;
  resumeFileName: string | null;
  currentTopic: CurrentTopicInfo | null;
  matchLevel?: 'HIGH' | 'MEDIUM' | 'LOW' | null;
  matchNote?: string | null;
}

export interface LedgerItemResponse {
  id: number;
  bizType: string;
  bizId: string;
  deltaCredits: number;
  balanceAfter: number;
  createdAt: string;
}

export interface WalletSummaryResponse {
  balanceCredits: number;
  frozenCredits: number;
  ledgers: LedgerItemResponse[];
}

export interface CdkeyRedeemResponse {
  addedCredits: number;
  balanceCredits: number;
}

export interface DiagnosisTaskSummaryResponse {
  taskId: number;
  resumeId: number;
  fileName: string;
  targetRole: string;
  status: string;
  jdPreview: string;
  createdAt: string;
}

export interface DiagnosisTaskResponse {
  id: number;
  resumeId: number;
  targetRole: string;
  jdText: string | null;
  status: string;
  reportContent: string | null;
  modelUsed: string;
  costCredits: number;
  createdAt: string;
}

export interface DiagnosisChunkPayload {
  taskId: number;
  content: string;
  cached: boolean;
}

export interface DiagnosisDonePayload {
  taskId: number;
  cached: boolean;
  status: string;
}

export interface DiagnosisErrorPayload {
  taskId: number | null;
  message: string;
}

export interface InterviewChunkPayload {
  sessionId: number;
  round: number;
  content: string;
}

export interface InterviewDonePayload {
  sessionId: number;
  round: number;
  currentRound: number;
  finished: boolean;
}

export interface InterviewErrorPayload {
  sessionId: number | null;
  message: string;
}

export function getStoredToken(): string | null {
  return localStorage.getItem(TOKEN_STORAGE_KEY);
}

export function setStoredToken(token: string | null): void {
  if (token) {
    localStorage.setItem(TOKEN_STORAGE_KEY, token);
  } else {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
  }
}

export const apiClient = axios.create({
  baseURL: '',
  timeout: 120000,
});

apiClient.interceptors.request.use((config) => {
  const token = getStoredToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

apiClient.interceptors.response.use(
  (response) => response,
  (error: AxiosError<Result<unknown>>) => {
    const status = error.response?.status;
    const backendMessage = error.response?.data?.message;
    const message = backendMessage || (status ? `请求失败（HTTP ${status}）` : '网络连接异常，请确认后端服务已启动');
    if (status === 401) {
      setStoredToken(null);
      if (!window.location.pathname.startsWith('/login')) {
        window.location.href = '/login';
      }
    }
    return Promise.reject(new Error(message));
  },
);

function unwrap<T>(res: { data: Result<T> }): T {
  return res.data.data;
}

export const authApi = {
  register: (email: string, password: string) =>
    apiClient.post<Result<TokenResponse>>('/api/auth/register', { email, password }).then(unwrap),
  login: (email: string, password: string) =>
    apiClient.post<Result<TokenResponse>>('/api/auth/login', { email, password }).then(unwrap),
  me: () => apiClient.get<Result<UserMeResponse>>('/api/auth/me').then(unwrap),
};

export const resumeApi = {
  list: () => apiClient.get<Result<ResumeListItemResponse[]>>('/api/resumes').then(unwrap),
  detail: (id: number) => apiClient.get<Result<ResumeDetailResponse>>(`/api/resumes/${id}`).then(unwrap),
  upload: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return apiClient.post<Result<ResumeDetailResponse>>('/api/resumes/upload', form).then(unwrap);
  },
  remove: (id: number) => apiClient.delete<Result<null>>(`/api/resumes/${id}`).then(unwrap),
  fetchPdfObjectUrl: async (id: number): Promise<string> => {
    const token = getStoredToken();
    const res = await fetch(`/api/resumes/${id}/file`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    });
    if (!res.ok) {
      let message = `获取原始 PDF 失败（HTTP ${res.status}）`;
      try {
        const data = (await res.json()) as Result<unknown>;
        if (data?.message) message = data.message;
      } catch {
        // 非 JSON 响应时保留默认错误提示
      }
      throw new Error(message);
    }
    const blob = await res.blob();
    return URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }));
  },
};

export const diagnosisApi = {
  list: () => apiClient.get<Result<DiagnosisTaskSummaryResponse[]>>('/api/diagnosis').then(unwrap),
  detail: (taskId: number) =>
    apiClient.get<Result<DiagnosisTaskResponse>>(`/api/diagnosis/${taskId}`).then(unwrap),
};

export const interviewApi = {
  start: (resumeId: number, targetRole: TargetRole) =>
    apiClient.post<Result<StartInterviewResponse>>('/api/interviews/start', { resumeId, targetRole }).then(unwrap),
  list: () => apiClient.get<Result<InterviewListItemResponse[]>>('/api/interviews').then(unwrap),
  report: (sessionId: number) =>
    apiClient.get<Result<InterviewReportResponse>>(`/api/interviews/${sessionId}/report`).then(unwrap),
  finishEarly: (sessionId: number) =>
    apiClient.post<Result<InterviewReportResponse>>(`/api/interviews/${sessionId}/finish`).then(unwrap),
  regenerateReport: (sessionId: number) =>
    apiClient.post<Result<InterviewReportResponse>>(`/api/interviews/${sessionId}/regenerate-report`).then(unwrap),
  remove: (sessionId: number) =>
    apiClient.delete<Result<null>>(`/api/interviews/${sessionId}`).then(unwrap),
};

export const walletApi = {
  summary: () => apiClient.get<Result<WalletSummaryResponse>>('/api/wallet/summary').then(unwrap),
  redeem: (code: string) =>
    apiClient.post<Result<CdkeyRedeemResponse>>('/api/pay/cdkey/redeem', { code }).then(unwrap),
};

export function formatDateTime(value?: string | null): string {
  if (!value) return '-';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  return d.toLocaleString('zh-CN', { hour12: false });
}

export const ROLE_LABELS: Record<string, string> = {
  Java_Backend: 'Java 后端开发',
  AI_Agent: 'AI / 大模型应用',
  Frontend: '前端开发',
  Product_Manager: '产品经理',
  Data_Analyst: '数据分析',
  Operations: '运营 / 市场',
};

export function getRoleDisplayName(role: string): string {
  return ROLE_LABELS[role] || role;
}

export const PARSE_STATUS_LABELS: Record<string, string> = {
  PENDING: '排队解析中',
  PARSING: '解析中',
  SUCCESS: '解析完成',
  FAILED: '解析失败',
};
