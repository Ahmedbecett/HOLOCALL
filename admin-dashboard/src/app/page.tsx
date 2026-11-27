'use client';

import React from 'react';
import {
  Users, Phone, MessageSquare, AlertTriangle,
  UserPlus, Activity, Shield, Server
} from 'lucide-react';

export default function Dashboard() {
  return (
    <div className="min-h-screen bg-[#090B12]">
      {/* Sidebar */}
      <aside className="fixed left-0 top-0 h-full w-64 bg-[#121827] border-r border-[#2A3040] p-6">
        <h1 className="text-2xl font-bold text-[#397BFF] mb-8">HOLOCALL</h1>
        <nav className="space-y-4">
          <NavItem icon={<Activity size={20} />} label="Dashboard" active />
          <NavItem icon={<Users size={20} />} label="Users" />
          <NavItem icon={<UserPlus size={20} />} label="Avatars" />
          <NavItem icon={<Phone size={20} />} label="Calls" />
          <NavItem icon={<MessageSquare size={20} />} label="Reports" />
          <NavItem icon={<Shield size={20} />} label="Moderation" />
          <NavItem icon={<Server size={20} />} label="API Health" />
        </nav>
      </aside>

      {/* Main Content */}
      <main className="ml-64 p-8">
        <h2 className="text-3xl font-bold mb-8">Dashboard Overview</h2>

        {/* Stats Grid */}
        <div className="grid grid-cols-4 gap-6 mb-8">
          <StatCard title="Total Users" value="12,847" change="+2.4%" icon={<Users className="text-[#397BFF]" />} />
          <StatCard title="Active Calls" value="342" change="+12%" icon={<Phone className="text-[#28C98A]" />} />
          <StatCard title="Messages Today" value="89,412" change="+5.1%" icon={<MessageSquare className="text-[#875BFF]" />} />
          <StatCard title="Pending Reports" value="23" change="-3" icon={<AlertTriangle className="text-[#FFB547]" />} />
        </div>

        {/* Charts Section */}
        <div className="grid grid-cols-2 gap-6">
          <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040]">
            <h3 className="text-lg font-semibold mb-4">User Growth</h3>
            <div className="h-64 flex items-end justify-around">
              {[40, 65, 45, 80, 55, 90, 70, 85, 60, 95, 75, 100].map((h, i) => (
                <div key={i} className="w-6 bg-[#397BFF] rounded-t" style={{ height: `${h}%` }} />
              ))}
            </div>
          </div>
          <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040]">
            <h3 className="text-lg font-semibold mb-4">Call Volume</h3>
            <div className="h-64 flex items-end justify-around">
              {[30, 50, 70, 45, 85, 60, 90, 55, 75, 65, 95, 80].map((h, i) => (
                <div key={i} className="w-6 bg-[#875BFF] rounded-t" style={{ height: `${h}%` }} />
              ))}
            </div>
          </div>
        </div>

        {/* Recent Activity */}
        <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040] mt-6">
          <h3 className="text-lg font-semibold mb-4">Recent Activity</h3>
          <div className="space-y-3">
            {[
              { user: 'ahmed', action: 'Created avatar', time: '2 min ago' },
              { user: 'sara', action: 'Started call with omar', time: '5 min ago' },
              { user: 'lana', action: 'Reported user', time: '12 min ago' },
              { user: 'kareem', action: 'Updated profile', time: '18 min ago' },
            ].map((item, i) => (
              <div key={i} className="flex items-center justify-between py-2 border-b border-[#2A3040]">
                <span className="text-[#397BFF] font-medium">@{item.user}</span>
                <span className="text-gray-400">{item.action}</span>
                <span className="text-gray-500 text-sm">{item.time}</span>
              </div>
            ))}
          </div>
        </div>
      </main>
    </div>
  );
}

function NavItem({ icon, label, active }: { icon: React.ReactNode; label: string; active?: boolean }) {
  return (
    <div className={`flex items-center gap-3 px-4 py-3 rounded-xl cursor-pointer transition-colors ${
      active ? 'bg-[#397BFF]/20 text-[#397BFF]' : 'text-[#A5AEC0] hover:bg-[#1E2333]'
    }`}>
      {icon}
      <span className="font-medium">{label}</span>
    </div>
  );
}

function StatCard({ title, value, change, icon }: { title: string; value: string; change: string; icon: React.ReactNode }) {
  return (
    <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040]">
      <div className="flex items-center justify-between mb-4">
        <span className="text-[#A5AEC0] text-sm">{title}</span>
        {icon}
      </div>
      <div className="text-3xl font-bold">{value}</div>
      <div className="text-[#28C98A] text-sm mt-2">{change}</div>
    </div>
  );
}
