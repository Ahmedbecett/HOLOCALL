'use client';

import React, { useState } from 'react';

export default function HOLOCALLDemo() {
  const [currentScreen, setCurrentScreen] = useState('home');
  const [showCall, setShowCall] = useState(false);

  return (
    <div className="min-h-screen bg-[#090B12] text-white">
      {/* Hero Section */}
      <header className="relative overflow-hidden">
        <div className="absolute inset-0 bg-gradient-to-b from-[#397BFF]/20 to-transparent" />
        <div className="relative max-w-7xl mx-auto px-6 py-16 text-center">
          <h1 className="text-6xl font-bold bg-gradient-to-r from-[#397BFF] to-[#875BFF] bg-clip-text text-transparent mb-4">
            HOLOCALL
          </h1>
          <p className="text-xl text-gray-400 mb-2">See the person. Feel the presence.</p>
          <p className="text-gray-500">منصة اتصال اجتماعي بشخصيات بشرية ثلاثية الأبعاد واقعية</p>
        </div>
      </header>

      {/* Live Preview Section */}
      <section className="max-w-7xl mx-auto px-6 py-12">
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-8">
          {/* Phone Preview */}
          <div className="lg:col-span-1 flex justify-center">
            <div className="phone-frame">
              <div className="phone-notch" />
              <div className="h-full overflow-y-auto">
                {currentScreen === 'home' && <HomeScreen onNavigate={setCurrentScreen} onCall={() => setShowCall(true)} />}
                {currentScreen === 'contacts' && <ContactsScreen onNavigate={setCurrentScreen} onCall={() => setShowCall(true)} />}
                {currentScreen === 'calls' && <CallsScreen onNavigate={setCurrentScreen} />}
                {currentScreen === 'messages' && <MessagesScreen onNavigate={setCurrentScreen} />}
                {currentScreen === 'profile' && <ProfileScreen onNavigate={setCurrentScreen} />}
              </div>
            </div>
          </div>

          {/* Info Panel */}
          <div className="lg:col-span-2 space-y-6">
            <div className="bg-[#121827] rounded-2xl p-6 border border-[#2A3040]">
              <h2 className="text-2xl font-bold mb-4">🎮 Interactive Preview</h2>
              <p className="text-gray-400 mb-6">
                This is a live preview of the HOLOCALL Android app. Navigate between screens using the bottom navigation.
              </p>

              <div className="grid grid-cols-2 gap-4 mb-6">
                <PreviewButton label="🏠 Home" onClick={() => setCurrentScreen('home')} active={currentScreen === 'home'} />
                <PreviewButton label="👥 Contacts" onClick={() => setCurrentScreen('contacts')} active={currentScreen === 'contacts'} />
                <PreviewButton label="📞 Calls" onClick={() => setCurrentScreen('calls')} active={currentScreen === 'calls'} />
                <PreviewButton label="💬 Messages" onClick={() => setCurrentScreen('messages')} active={currentScreen === 'messages'} />
                <PreviewButton label="👤 Profile" onClick={() => setCurrentScreen('profile')} active={currentScreen === 'profile'} />
                <PreviewButton label="📱 Incoming Call" onClick={() => setShowCall(true)} />
              </div>
            </div>

            {/* Download Section */}
            <div className="bg-gradient-to-br from-[#397BFF]/20 to-[#875BFF]/20 rounded-2xl p-6 border border-[#397BFF]/30">
              <h2 className="text-2xl font-bold mb-4">📥 Download & Test on Two Phones</h2>
              <div className="space-y-4">
                <div className="bg-[#090B12] rounded-xl p-4">
                  <h3 className="font-semibold text-[#397BFF] mb-2">Step 1: Fork the Repository</h3>
                  <code className="text-sm text-gray-300 bg-[#121827] px-3 py-2 rounded block">
                    git clone https://github.com/Ahmedbecett/HOLOCALL.git
                  </code>
                </div>
                <div className="bg-[#090B12] rounded-xl p-4">
                  <h3 className="font-semibold text-[#875BFF] mb-2">Step 2: Build APK</h3>
                  <code className="text-sm text-gray-300 bg-[#121827] px-3 py-2 rounded block">
                    cd android && ./gradlew assembleDebug
                  </code>
                </div>
                <div className="bg-[#090B12] rounded-xl p-4">
                  <h3 className="font-semibold text-[#28C98A] mb-2">Step 3: Install on Two Phones</h3>
                  <p className="text-sm text-gray-400">
                    Install the APK on two Android devices. Create accounts on both, add each other as friends, then start a call!
                  </p>
                </div>
              </div>
            </div>

            {/* Features */}
            <div className="grid grid-cols-2 gap-4">
              <FeatureCard icon="🎭" title="3D Avatar" desc="Realistic digital humans" />
              <FeatureCard icon="💋" title="Lip Sync" desc="Real-time mouth movement" />
              <FeatureCard icon="📹" title="HD Calls" desc="WebRTC video calling" />
              <FeatureCard icon="🌍" title="Multi-language" desc="AR / EN / FR support" />
            </div>
          </div>
        </div>
      </section>

      {/* Incoming Call Modal */}
      {showCall && (
        <div className="fixed inset-0 bg-black/80 flex items-center justify-center z-50" onClick={() => setShowCall(false)}>
          <div className="bg-[#090B12] rounded-3xl p-8 max-w-sm w-full mx-4 border border-[#397BFF]/30" onClick={e => e.stopPropagation()}>
            <div className="text-center">
              <div className="relative inline-block mb-6">
                <div className="w-32 h-32 rounded-full bg-[#397BFF]/20 flex items-center justify-center glow-effect">
                  <span className="text-6xl">👤</span>
                </div>
                <div className="absolute inset-0 rounded-full border-4 border-[#397BFF] pulse-ring" />
              </div>
              <h3 className="text-2xl font-bold mb-2">Ahmed</h3>
              <p className="text-gray-400 mb-8">Incoming HOLOGRAM call...</p>
              <div className="flex justify-center gap-6">
                <button className="w-16 h-16 rounded-full bg-[#F05C69] flex items-center justify-center text-2xl" onClick={() => setShowCall(false)}>
                  📵
                </button>
                <button className="w-16 h-16 rounded-full bg-[#28C98A] flex items-center justify-center text-2xl" onClick={() => { setShowCall(false); setCurrentScreen('calls'); }}>
                  📞
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Footer */}
      <footer className="border-t border-[#2A3040] py-8 mt-16">
        <div className="max-w-7xl mx-auto px-6 text-center text-gray-500">
          <p>HOLOCALL v1.0 — See the person. Feel the presence.</p>
          <p className="text-sm mt-2">Built with ❤️ using Kotlin, NestJS, Unity & WebRTC</p>
        </div>
      </footer>
    </div>
  );
}

function PreviewButton({ label, onClick, active }: { label: string; onClick: () => void; active?: boolean }) {
  return (
    <button
      onClick={onClick}
      className={`w-full py-3 rounded-xl font-medium transition-all ${
        active ? 'bg-[#397BFF] text-white' : 'bg-[#1E2333] text-gray-400 hover:bg-[#2A3040]'
      }`}
    >
      {label}
    </button>
  );
}

function FeatureCard({ icon, title, desc }: { icon: string; title: string; desc: string }) {
  return (
    <div className="bg-[#121827] rounded-xl p-4 border border-[#2A3040]">
      <div className="text-2xl mb-2">{icon}</div>
      <h3 className="font-semibold text-sm">{title}</h3>
      <p className="text-xs text-gray-500">{desc}</p>
    </div>
  );
}

// Screen Components
function HomeScreen({ onNavigate, onCall }: any) {
  return (
    <div className="h-full flex flex-col">
      <div className="bg-[#090B12] p-4 pt-12 border-b border-[#2A3040]">
        <h1 className="text-xl font-bold text-[#397BFF]">HOLOCALL</h1>
      </div>
      <div className="flex-1 p-4 overflow-y-auto">
        <div className="bg-[#1E2333] rounded-2xl p-4 mb-4 text-center">
          <div className="w-20 h-20 mx-auto rounded-full bg-[#397BFF]/20 flex items-center justify-center mb-2">
            <span className="text-3xl">👤</span>
          </div>
          <p className="font-semibold">My Avatar</p>
          <p className="text-xs text-gray-500">@myusername</p>
        </div>
        <h3 className="font-semibold mb-3 text-sm">Recent Contacts</h3>
        {['Ahmed', 'Sara', 'Omar', 'Lana'].map((name, i) => (
          <div key={i} className="flex items-center justify-between bg-[#1E2333] rounded-xl p-3 mb-2" onClick={onCall}>
            <div className="flex items-center gap-3">
              <div className="w-10 h-10 rounded-full bg-[#397BFF]/20 flex items-center justify-center">
                <span className="text-lg">👤</span>
              </div>
              <div>
                <p className="text-sm font-medium">{name}</p>
                <p className="text-xs text-[#28C98A]">Online</p>
              </div>
            </div>
            <button className="text-[#397BFF]">📞</button>
          </div>
        ))}
      </div>
      <BottomNav current="home" onNavigate={onNavigate} />
    </div>
  );
}

function ContactsScreen({ onNavigate, onCall }: any) {
  return (
    <div className="h-full flex flex-col">
      <div className="bg-[#090B12] p-4 pt-12 border-b border-[#2A3040]">
        <h1 className="text-xl font-bold">Contacts</h1>
      </div>
      <div className="flex-1 p-4 overflow-y-auto">
        <input className="w-full bg-[#1E2333] rounded-xl px-4 py-3 text-sm mb-4 outline-none border border-[#2A3040] focus:border-[#397BFF]" placeholder="Search contacts..." />
        {['Ahmed', 'Sara', 'Omar', 'Lana', 'Kareem'].map((name, i) => (
          <div key={i} className="flex items-center justify-between bg-[#1E2333] rounded-xl p-3 mb-2" onClick={onCall}>
            <div className="flex items-center gap-3">
              <div className="w-10 h-10 rounded-full bg-[#397BFF]/20 flex items-center justify-center"><span className="text-lg">👤</span></div>
              <div>
                <p className="text-sm font-medium">{name}</p>
                <p className="text-xs text-gray-500">{i % 2 === 0 ? 'Online' : 'Offline'}</p>
              </div>
            </div>
            <button className="text-[#397BFF]">📞</button>
          </div>
        ))}
      </div>
      <BottomNav current="contacts" onNavigate={onNavigate} />
    </div>
  );
}

function CallsScreen({ onNavigate }: any) {
  return (
    <div className="h-full flex flex-col">
      <div className="bg-[#090B12] p-4 pt-12 border-b border-[#2A3040]">
        <h1 className="text-xl font-bold">Call History</h1>
      </div>
      <div className="flex-1 p-4 overflow-y-auto">
        {[
          { name: 'Ahmed', time: 'Today, 10:45 PM', type: 'outgoing', duration: '12:34' },
          { name: 'Sara', time: 'Today, 8:30 PM', type: 'incoming', duration: '5:21' },
          { name: 'Omar', time: 'Yesterday, 7:12 PM', type: 'missed', duration: null },
          { name: 'Lana', time: 'Yesterday, 5:20 PM', type: 'incoming', duration: '3:45' },
        ].map((call, i) => (
          <div key={i} className="flex items-center justify-between bg-[#1E2333] rounded-xl p-3 mb-2">
            <div className="flex items-center gap-3">
              <div className="w-10 h-10 rounded-full bg-[#397BFF]/20 flex items-center justify-center"><span className="text-lg">👤</span></div>
              <div>
                <p className="text-sm font-medium">{call.name}</p>
                <p className="text-xs text-gray-500 flex items-center gap-1">
                  <span>{call.type === 'outgoing' ? '📤' : call.type === 'incoming' ? '📥' : '❌'}</span>
                  {call.time}
                </p>
              </div>
            </div>
            {call.duration && <span className="text-xs text-gray-500">{call.duration}</span>}
          </div>
        ))}
      </div>
      <BottomNav current="calls" onNavigate={onNavigate} />
    </div>
  );
}

function MessagesScreen({ onNavigate }: any) {
  return (
    <div className="h-full flex flex-col">
      <div className="bg-[#090B12] p-4 pt-12 border-b border-[#2A3040]">
        <h1 className="text-xl font-bold">Messages</h1>
      </div>
      <div className="flex-1 p-4 overflow-y-auto">
        {[
          { name: 'Ahmed', msg: 'Hey! Ready for the call?', time: '2m', unread: 2 },
          { name: 'Sara', msg: 'Your avatar looks amazing! 🎉', time: '15m', unread: 0 },
          { name: 'Omar', msg: 'See you tomorrow', time: '1h', unread: 1 },
        ].map((chat, i) => (
          <div key={i} className="flex items-center gap-3 bg-[#1E2333] rounded-xl p-3 mb-2">
            <div className="w-12 h-12 rounded-full bg-[#397BFF]/20 flex items-center justify-center"><span className="text-xl">👤</span></div>
            <div className="flex-1">
              <div className="flex justify-between">
                <p className="text-sm font-medium">{chat.name}</p>
                <span className="text-xs text-gray-500">{chat.time}</span>
              </div>
              <p className="text-xs text-gray-400 truncate">{chat.msg}</p>
            </div>
            {chat.unread > 0 && (
              <div className="w-5 h-5 rounded-full bg-[#397BFF] flex items-center justify-center text-xs">{chat.unread}</div>
            )}
          </div>
        ))}
      </div>
      <BottomNav current="messages" onNavigate={onNavigate} />
    </div>
  );
}

function ProfileScreen({ onNavigate }: any) {
  return (
    <div className="h-full flex flex-col">
      <div className="bg-[#090B12] p-4 pt-12 border-b border-[#2A3040]">
        <h1 className="text-xl font-bold">Profile</h1>
      </div>
      <div className="flex-1 p-4 overflow-y-auto">
        <div className="text-center mb-6">
          <div className="w-24 h-24 mx-auto rounded-full bg-[#397BFF]/20 flex items-center justify-center mb-3">
            <span className="text-4xl">👤</span>
          </div>
          <h2 className="text-xl font-bold">My Name</h2>
          <p className="text-gray-500">@myusername</p>
        </div>
        <div className="bg-[#1E2333] rounded-xl p-4 mb-3">
          <p className="text-sm text-gray-400">Avatar Status</p>
          <p className="text-[#28C98A] font-medium">✅ Completed</p>
        </div>
        <div className="bg-[#1E2333] rounded-xl p-4 mb-3">
          <p className="text-sm text-gray-400">Friends</p>
          <p className="font-medium">24 friends</p>
        </div>
      </div>
      <BottomNav current="profile" onNavigate={onNavigate} />
    </div>
  );
}

function BottomNav({ current, onNavigate }: { current: string; onNavigate: (screen: string) => void }) {
  const items = [
    { id: 'home', icon: '🏠', label: 'Home' },
    { id: 'contacts', icon: '👥', label: 'Contacts' },
    { id: 'calls', icon: '📞', label: 'Calls' },
    { id: 'messages', icon: '💬', label: 'Messages' },
    { id: 'profile', icon: '👤', label: 'Profile' },
  ];
  return (
    <div className="bg-[#121827] border-t border-[#2A3040] px-2 py-2 flex justify-around">
      {items.map(item => (
        <button
          key={item.id}
          onClick={() => onNavigate(item.id)}
          className={`flex flex-col items-center py-1 px-3 rounded-lg transition-all ${
            current === item.id ? 'text-[#397BFF]' : 'text-gray-500'
          }`}
        >
          <span className="text-lg">{item.icon}</span>
          <span className="text-xs mt-0.5">{item.label}</span>
        </button>
      ))}
    </div>
  );
}
