'use client';

import React, { useCallback, useEffect, useState } from 'react';
import {
  Users,
  Phone,
  MessageSquare,
  AlertTriangle,
  Activity,
  Shield,
  Server,
  RefreshCw,
  CheckCircle2,
  XCircle,
  CreditCard,
} from 'lucide-react';

interface DashboardStats {
  totalUsers: number;
  activeUsers: number;
  suspendedUsers: number;
  totalCalls: number;
  activeCalls: number;
  totalMessages: number;
  pendingReports: number;
  activeSubscriptions: number;
  avatarJobs: { pending: number; failed: number };
  systemHealth: {
    database: { ok: boolean; latencyMs: number };
    turn: {
      turnConfigured: boolean;
      provider: string;
      grantsLastHour: number;
      quotaBlocks: number;
    };
    gemini: {
      configured: boolean;
      model: string;
      lastFailure: { status: number; hint: string } | null;
    };
    uptimeSeconds: number;
    timestamp: string;
  };
}

interface ReportItem {
  id: string;
  reportType: string;
  description: string | null;
  status: string;
  createdAt: string;
  reporter?: { username: string };
  reportedUser?: { username: string; accountStatus: string };
}

interface AuditItem {
  id: string;
  action: string;
  resource: string;
  createdAt: string;
  performer?: { username: string } | null;
  target?: { username: string } | null;
}

type TabKey = 'overview' | 'reports' | 'health' | 'audit';

const DEFAULT_API_BASE = (
  process.env.NEXT_PUBLIC_API_URL || 'https://holocall-backend.vercel.app'
).replace(/\/+$/, '');

export default function Dashboard() {
  const [tab, setTab] = useState<TabKey>('overview');
  const [apiBase, setApiBase] = useState(DEFAULT_API_BASE);
  const [token, setToken] = useState('');
  const [adminKey, setAdminKey] = useState('');
  const [stats, setStats] = useState<DashboardStats | null>(null);
  const [reports, setReports] = useState<ReportItem[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const authHeaders = useCallback((): Record<string, string> => {
    const headers: Record<string, string> = { 'Content-Type': 'application/json' };
    if (token.trim()) headers.Authorization = `Bearer ${token.trim()}`;
    if (adminKey.trim()) headers['x-admin-api-key'] = adminKey.trim();
    return headers;
  }, [token, adminKey]);

  const fetchAll = useCallback(async () => {
    if (!token.trim() && !adminKey.trim()) return;
    setLoading(true);
    setError(null);
    try {
      const headers = authHeaders();
      const [statsRes, reportsRes, auditRes] = await Promise.all([
        fetch(`${apiBase}/api/v1/admin/stats`, { headers }),
        fetch(`${apiBase}/api/v1/admin/reports?limit=25`, { headers }),
        fetch(`${apiBase}/api/v1/admin/audit-logs?limit=25`, { headers }),
      ]);

      if (!statsRes.ok) {
        const msg = await statsRes.text().catch(() => statsRes.statusText);
        throw new Error(`Admin API HTTP ${statsRes.status}: ${msg.slice(0, 180)}`);
      }

      const [statsJson, reportsJson, auditJson] = await Promise.all([
        statsRes.json(),
        reportsRes.ok ? reportsRes.json() : { reports: [] },
        auditRes.ok ? auditRes.json() : [],
      ]);

      setStats(statsJson);
      setReports(Array.isArray(reportsJson.reports) ? reportsJson.reports : []);
      setAuditLogs(Array.isArray(auditJson) ? auditJson : []);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load admin metrics');
    } finally {
      setLoading(false);
    }
  }, [apiBase, authHeaders, token, adminKey]);

  useEffect(() => {
    if (token.trim() || adminKey.trim()) {
      fetchAll();
    }
  }, [fetchAll, token, adminKey]);

  const handleReviewReport = async (reportId: string, action: 'RESOLVE' | 'DISMISS') => {
    try {
      const res = await fetch(`${apiBase}/api/v1/admin/reports/${reportId}/review`, {
        method: 'POST',
        headers: authHeaders(),
        body: JSON.stringify({ action }),
      });
      if (!res.ok) throw new Error(`Failed to update report (HTTP ${res.status})`);
      await fetchAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Report action failed');
    }
  };

  return (
    <div className="min-h-screen bg-[#090B12] text-white">
      <aside className="fixed left-0 top-0 h-full w-64 bg-[#121827] border-r border-[#2A3040] p-6">
        <h1 className="text-2xl font-bold text-[#397BFF] mb-2">HOLOCALL</h1>
        <p className="text-xs text-[#A5AEC0] mb-8">Live Operations Console</p>
        <nav className="space-y-3">
          <NavItem
            icon={<Activity size={20} />}
            label="Overview"
            active={tab === 'overview'}
            onClick={() => setTab('overview')}
          />
          <NavItem
            icon={<AlertTriangle size={20} />}
            label={`Reports${stats ? ` (${stats.pendingReports})` : ''}`}
            active={tab === 'reports'}
            onClick={() => setTab('reports')}
          />
          <NavItem
            icon={<Server size={20} />}
            label="System Health"
            active={tab === 'health'}
            onClick={() => setTab('health')}
          />
          <NavItem
            icon={<Shield size={20} />}
            label="Audit Log"
            active={tab === 'audit'}
            onClick={() => setTab('audit')}
          />
        </nav>
      </aside>

      <main className="ml-64 p-8">
        <div className="flex flex-wrap items-center justify-between gap-4 mb-6">
          <div>
            <h2 className="text-3xl font-bold">Dashboard Overview</h2>
            <p className="text-sm text-[#A5AEC0] mt-1">
              Connected to <span className="text-white font-mono">{apiBase}</span>
            </p>
          </div>
          <button
            onClick={fetchAll}
            disabled={loading}
            className="flex items-center gap-2 px-4 py-2 rounded-xl bg-[#397BFF] hover:bg-[#2E6AE6] disabled:opacity-50 font-medium"
          >
            <RefreshCw size={16} className={loading ? 'animate-spin' : ''} />
            Refresh Live Data
          </button>
        </div>

        {/* Auth bar (session-only; never persisted to source) */}
        <div className="bg-[#121827] rounded-2xl p-4 border border-[#2A3040] mb-6 grid grid-cols-1 md:grid-cols-3 gap-4">
          <input
            value={apiBase}
            onChange={(e) => setApiBase(e.target.value)}
            placeholder="Backend API Base URL"
            className="bg-[#090B12] border border-[#2A3040] rounded-xl px-3 py-2 text-sm"
          />
          <input
            type="password"
            value={token}
            onChange={(e) => setToken(e.target.value)}
            placeholder="Admin Bearer JWT Token"
            className="bg-[#090B12] border border-[#2A3040] rounded-xl px-3 py-2 text-sm"
          />
          <input
            type="password"
            value={adminKey}
            onChange={(e) => setAdminKey(e.target.value)}
            placeholder="Optional x-admin-api-key"
            className="bg-[#090B12] border border-[#2A3040] rounded-xl px-3 py-2 text-sm"
          />
        </div>

        {error && (
          <div className="mb-6 rounded-xl border border-red-500/40 bg-red-500/10 p-4 text-sm text-red-300">
            {error}
          </div>
        )}

        {!stats && !loading && (
          <div className="bg-[#121827] rounded-2xl p-8 border border-[#2A3040] text-center text-[#A5AEC0]">
            Enter an authenticated Admin JWT token or Admin API key above and click{' '}
            <strong className="text-white">Refresh Live Data</strong> to load live telemetry from{' '}
            <code>/api/v1/admin/stats</code>.
          </div>
        )}

        {stats && (tab === 'overview' || tab === 'health') && (
          <>
            <div className="grid grid-cols-1 md:grid-cols-4 gap-6 mb-8">
              <StatCard
                title="Total Users"
                value={stats.totalUsers.toLocaleString()}
                subtitle={`${stats.activeUsers} active · ${stats.suspendedUsers} suspended`}
                icon={<Users className="text-[#397BFF]" />}
              />
              <StatCard
                title="Active Calls"
                value={stats.activeCalls.toLocaleString()}
                subtitle={`${stats.totalCalls.toLocaleString()} total calls`}
                icon={<Phone className="text-[#28C98A]" />}
              />
              <StatCard
                title="Messages"
                value={stats.totalMessages.toLocaleString()}
                subtitle={`Avatar jobs pending: ${stats.avatarJobs.pending}`}
                icon={<MessageSquare className="text-[#875BFF]" />}
              />
              <StatCard
                title="Pending Reports"
                value={stats.pendingReports.toLocaleString()}
                subtitle={`Paid subscriptions: ${stats.activeSubscriptions}`}
                icon={<AlertTriangle className="text-[#FFB547]" />}
              />
            </div>

            <div className="grid grid-cols-1 md:grid-cols-3 gap-6 mb-8">
              <HealthCard
                title="PostgreSQL (Supabase)"
                ok={stats.systemHealth.database.ok}
                detail={`Latency: ${stats.systemHealth.database.latencyMs} ms`}
              />
              <HealthCard
                title={`WebRTC TURN (${stats.systemHealth.turn.provider})`}
                ok={stats.systemHealth.turn.turnConfigured}
                detail={`Grants (1h): ${stats.systemHealth.turn.grantsLastHour} · Quota blocks: ${stats.systemHealth.turn.quotaBlocks}`}
              />
              <HealthCard
                title={`Gemini AI (${stats.systemHealth.gemini.model})`}
                ok={stats.systemHealth.gemini.configured && !stats.systemHealth.gemini.lastFailure}
                detail={
                  stats.systemHealth.gemini.lastFailure
                    ? `Last error HTTP ${stats.systemHealth.gemini.lastFailure.status}`
                    : stats.systemHealth.gemini.configured
                      ? 'Configured & ready'
                      : 'Not configured'
                }
              />
            </div>
          </>
        )}

        {stats && (tab === 'overview' || tab === 'reports') && (
          <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040] mb-8">
            <h3 className="text-lg font-semibold mb-4 flex items-center gap-2">
              <AlertTriangle size={18} className="text-[#FFB547]" /> Moderation Reports
            </h3>
            {reports.length === 0 ? (
              <p className="text-sm text-[#A5AEC0]">No reports found.</p>
            ) : (
              <div className="space-y-3">
                {reports.map((rep) => (
                  <div
                    key={rep.id}
                    className="flex flex-wrap items-center justify-between gap-4 py-3 border-b border-[#2A3040]"
                  >
                    <div>
                      <span className="font-semibold text-[#397BFF]">{rep.reportType}</span>{' '}
                      <span className="text-xs px-2 py-0.5 rounded bg-[#1E2333] ml-2">
                        {rep.status}
                      </span>
                      <p className="text-sm text-[#A5AEC0] mt-1">
                        @{rep.reporter?.username || 'unknown'} reported @
                        {rep.reportedUser?.username || 'unknown'}
                        {rep.description ? ` — ${rep.description}` : ''}
                      </p>
                    </div>
                    {rep.status === 'PENDING' && (
                      <div className="flex gap-2">
                        <button
                          onClick={() => handleReviewReport(rep.id, 'RESOLVE')}
                          className="px-3 py-1.5 rounded-lg bg-[#28C98A]/20 text-[#28C98A] text-xs font-semibold hover:bg-[#28C98A]/30"
                        >
                          Resolve
                        </button>
                        <button
                          onClick={() => handleReviewReport(rep.id, 'DISMISS')}
                          className="px-3 py-1.5 rounded-lg bg-[#2A3040] text-gray-300 text-xs font-semibold hover:bg-[#3A4256]"
                        >
                          Dismiss
                        </button>
                      </div>
                    )}
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {stats && (tab === 'overview' || tab === 'audit') && (
          <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040]">
            <h3 className="text-lg font-semibold mb-4 flex items-center gap-2">
              <CreditCard size={18} className="text-[#397BFF]" /> Recent Admin Audit Logs
            </h3>
            {auditLogs.length === 0 ? (
              <p className="text-sm text-[#A5AEC0]">No audit log events recorded yet.</p>
            ) : (
              <div className="space-y-3">
                {auditLogs.map((item) => (
                  <div
                    key={item.id}
                    className="flex items-center justify-between py-2 border-b border-[#2A3040] text-sm"
                  >
                    <span className="text-[#397BFF] font-medium">
                      @{item.performer?.username || 'system'}
                    </span>
                    <span className="text-gray-300">
                      {item.action} ({item.resource})
                      {item.target ? ` -> @${item.target.username}` : ''}
                    </span>
                    <span className="text-gray-500 text-xs">
                      {new Date(item.createdAt).toLocaleString()}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </main>
    </div>
  );
}

function NavItem({
  icon,
  label,
  active,
  onClick,
}: {
  icon: React.ReactNode;
  label: string;
  active?: boolean;
  onClick: () => void;
}) {
  return (
    <button
      onClick={onClick}
      className={`w-full flex items-center gap-3 px-4 py-3 rounded-xl cursor-pointer transition-colors text-left ${
        active ? 'bg-[#397BFF]/20 text-[#397BFF]' : 'text-[#A5AEC0] hover:bg-[#1E2333]'
      }`}
    >
      {icon}
      <span className="font-medium">{label}</span>
    </button>
  );
}

function StatCard({
  title,
  value,
  subtitle,
  icon,
}: {
  title: string;
  value: string;
  subtitle: string;
  icon: React.ReactNode;
}) {
  return (
    <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040]">
      <div className="flex items-center justify-between mb-4">
        <span className="text-[#A5AEC0] text-sm">{title}</span>
        {icon}
      </div>
      <div className="text-3xl font-bold">{value}</div>
      <div className="text-[#28C98A] text-xs mt-2">{subtitle}</div>
    </div>
  );
}

function HealthCard({ title, ok, detail }: { title: string; ok: boolean; detail: string }) {
  return (
    <div className="bg-[#121827] rounded-2xl p-5 border border-[#2A3040]">
      <div className="flex items-center justify-between mb-2">
        <span className="font-semibold text-sm">{title}</span>
        {ok ? (
          <CheckCircle2 size={18} className="text-[#28C98A]" />
        ) : (
          <XCircle size={18} className="text-red-400" />
        )}
      </div>
      <p className="text-xs text-[#A5AEC0]">{detail}</p>
    </div>
  );
}
