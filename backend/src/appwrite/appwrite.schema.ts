/**
 * Appwrite schema for HOLOCALL — the 14 requested collections.
 *
 * Appwrite is DOCUMENT-based (not PostgreSQL) — Prisma does NOT apply here.
 * This module is the single source of truth for the document model and the
 * indexes; a typed repository layer (appwrite.repository.ts) mediates access.
 *
 * Every collection uses documentSecurity: true (platform-level), and all
 * access flows through the backend API with explicit userId ownership
 * attributes + query validation — user data is never exposed across accounts.
 * `neonId` attributes keep the stable UUID mapping to the existing Neon rows
 * so the one-shot migration can key on them (and roll back safely).
 */

export interface AttributeSpec {
  kind: 'string' | 'integer' | 'boolean' | 'datetime';
  key: string;
  size?: number;
  required?: boolean;
  array?: boolean;
}

export interface CollectionSpec {
  id: string;
  name: string;
  attributes: AttributeSpec[];
  indexes: Array<{ key: string; type: 'key' | 'unique'; attributes: string[] }>;
}

export const HOLOCALL_DATABASE_ID = 'holocall_main';

export const COLLECTIONS: CollectionSpec[] = [
  {
    id: 'users',
    name: 'Users',
    attributes: [
      { kind: 'string', key: 'neonId', size: 36, required: true },
      { kind: 'string', key: 'username', size: 64, required: true },
      { kind: 'string', key: 'email', size: 256, required: true },
      { kind: 'string', key: 'displayName', size: 128, required: false },
      { kind: 'string', key: 'accountStatus', size: 16, required: true },
      { kind: 'boolean', key: 'emailVerified', required: true },
      { kind: 'datetime', key: 'createdAt', required: true },
      { kind: 'datetime', key: 'lastSeenAt', required: false },
    ],
    indexes: [
      { key: 'neonId_idx', type: 'unique', attributes: ['neonId'] },
      { key: 'username_idx', type: 'unique', attributes: ['username'] },
      { key: 'email_idx', type: 'unique', attributes: ['email'] },
    ],
  },
  {
    id: 'userProfiles',
    name: 'UserProfiles',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'username', size: 64, required: true },
      { kind: 'string', key: 'displayName', size: 128, required: false },
      { kind: 'string', key: 'bio', size: 2000, required: false },
      { kind: 'string', key: 'profileImageKey', size: 128, required: false },
      { kind: 'string', key: 'avatarPreviewKey', size: 128, required: false },
      { kind: 'boolean', key: 'isOnline', required: true },
      { kind: 'datetime', key: 'lastSeenAt', required: false },
    ],
    indexes: [
      { key: 'userId_idx', type: 'unique', attributes: ['userId'] },
      { key: 'username_idx', type: 'key', attributes: ['username'] },
    ],
  },
  {
    id: 'contacts',
    name: 'Contacts',
    attributes: [
      { kind: 'string', key: 'neonId', size: 36, required: true },
      { kind: 'string', key: 'requesterId', size: 36, required: true },
      { kind: 'string', key: 'receiverId', size: 36, required: true },
      { kind: 'string', key: 'status', size: 16, required: true },
      { kind: 'datetime', key: 'createdAt', required: true },
      { kind: 'datetime', key: 'updatedAt', required: true },
    ],
    indexes: [
      { key: 'neonId_idx', type: 'unique', attributes: ['neonId'] },
      { key: 'requesterId_idx', type: 'key', attributes: ['requesterId'] },
      { key: 'receiverId_idx', type: 'key', attributes: ['receiverId'] },
      { key: 'pair_idx', type: 'unique', attributes: ['requesterId', 'receiverId'] },
      { key: 'status_idx', type: 'key', attributes: ['status'] },
    ],
  },
  {
    id: 'conversations',
    name: 'Conversations',
    attributes: [
      { kind: 'string', key: 'neonId', size: 36, required: true },
      { kind: 'string', key: 'conversationType', size: 16, required: true },
      { kind: 'string', key: 'createdBy', size: 36, required: true },
      { kind: 'string', key: 'memberIds', size: 36, required: true, array: true },
      { kind: 'integer', key: 'memberCount', required: true },
      { kind: 'string', key: 'lastMessageType', size: 16, required: false },
      { kind: 'datetime', key: 'lastMessageAt', required: false },
    ],
    indexes: [
      { key: 'neonId_idx', type: 'unique', attributes: ['neonId'] },
      { key: 'members_idx', type: 'key', attributes: ['memberIds'] },
      { key: 'type_idx', type: 'key', attributes: ['conversationType'] },
    ],
  },
  {
    id: 'messages',
    name: 'Messages',
    attributes: [
      { kind: 'string', key: 'neonId', size: 36, required: true },
      { kind: 'string', key: 'conversationId', size: 36, required: true },
      { kind: 'string', key: 'senderId', size: 36, required: true },
      { kind: 'string', key: 'messageType', size: 16, required: true },
      { kind: 'string', key: 'content', size: 4000, required: false },
      { kind: 'string', key: 'mediaId', size: 64, required: false },
      { kind: 'string', key: 'replyToId', size: 64, required: false },
      { kind: 'string', key: 'reactionsJson', size: 4000, required: false },
      { kind: 'datetime', key: 'readAt', required: false },
      { kind: 'datetime', key: 'createdAt', required: true },
    ],
    indexes: [
      { key: 'neonId_idx', type: 'unique', attributes: ['neonId'] },
      { key: 'conv_created_idx', type: 'key', attributes: ['conversationId', 'createdAt'] },
      { key: 'sender_idx', type: 'key', attributes: ['senderId'] },
    ],
  },
  {
    id: 'messageStatus',
    name: 'MessageStatus',
    attributes: [
      { kind: 'string', key: 'messageId', size: 36, required: true },
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'status', size: 16, required: true },
      { kind: 'datetime', key: 'updatedAt', required: true },
    ],
    indexes: [
      { key: 'msg_user_idx', type: 'unique', attributes: ['messageId', 'userId'] },
      { key: 'user_idx', type: 'key', attributes: ['userId'] },
    ],
  },
  {
    id: 'userPresence',
    name: 'UserPresence',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'boolean', key: 'isOnline', required: true },
      { kind: 'datetime', key: 'lastSeenAt', required: true },
      { kind: 'string', key: 'lastDevice', size: 64, required: false },
    ],
    indexes: [{ key: 'userId_idx', type: 'unique', attributes: ['userId'] }],
  },
  {
    id: 'callHistory',
    name: 'CallHistory',
    attributes: [
      { kind: 'string', key: 'neonId', size: 36, required: true },
      { kind: 'string', key: 'callerId', size: 36, required: true },
      { kind: 'string', key: 'receiverId', size: 36, required: true },
      { kind: 'string', key: 'callType', size: 16, required: true },
      { kind: 'string', key: 'status', size: 16, required: true },
      { kind: 'datetime', key: 'startedAt', required: true },
      { kind: 'datetime', key: 'endedAt', required: false },
      { kind: 'integer', key: 'durationSec', required: false },
    ],
    indexes: [
      { key: 'neonId_idx', type: 'unique', attributes: ['neonId'] },
      { key: 'caller_idx', type: 'key', attributes: ['callerId'] },
      { key: 'receiver_idx', type: 'key', attributes: ['receiverId'] },
    ],
  },
  {
    id: 'callSettings',
    name: 'CallSettings',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'defaultCallType', size: 16, required: true },
      { kind: 'string', key: 'videoQuality', size: 16, required: true },
      { kind: 'string', key: 'allowFrom', size: 16, required: true },
    ],
    indexes: [{ key: 'userId_idx', type: 'unique', attributes: ['userId'] }],
  },
  {
    id: 'avatarProfiles',
    name: 'AvatarProfiles',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'neonAvatarId', size: 36, required: false },
      { kind: 'string', key: 'processingStatus', size: 16, required: true },
      { kind: 'string', key: 'previewKey', size: 128, required: false },
    ],
    indexes: [{ key: 'userId_idx', type: 'key', attributes: ['userId'] }],
  },
  {
    id: 'avatarCustomization',
    name: 'AvatarCustomization',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'customizationJson', size: 16000, required: false },
    ],
    indexes: [{ key: 'userId_idx', type: 'unique', attributes: ['userId'] }],
  },
  {
    id: 'deviceInformation',
    name: 'DeviceInformation',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'deviceName', size: 128, required: false },
      { kind: 'string', key: 'platform', size: 16, required: true },
      { kind: 'string', key: 'osVersion', size: 64, required: false },
      { kind: 'string', key: 'appVersion', size: 32, required: false },
      { kind: 'boolean', key: 'consentGiven', required: true }, // consent-gated (standing rule)
      { kind: 'datetime', key: 'lastSeenAt', required: true },
    ],
    indexes: [{ key: 'userId_idx', type: 'key', attributes: ['userId'] }],
  },
  {
    id: 'notifications',
    name: 'Notifications',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'type', size: 32, required: true },
      { kind: 'string', key: 'title', size: 128, required: true },
      { kind: 'string', key: 'body', size: 1000, required: false },
      { kind: 'string', key: 'dataJson', size: 4000, required: false },
      { kind: 'datetime', key: 'readAt', required: false },
      { kind: 'datetime', key: 'createdAt', required: true },
    ],
    indexes: [{ key: 'user_created_idx', type: 'key', attributes: ['userId', 'createdAt'] }],
  },
  {
    id: 'privacySettings',
    name: 'PrivacySettings',
    attributes: [
      { kind: 'string', key: 'userId', size: 36, required: true },
      { kind: 'string', key: 'profileVisibility', size: 16, required: true },
      { kind: 'boolean', key: 'allowStrangers', required: true },
      { kind: 'boolean', key: 'showOnline', required: true },
      { kind: 'string', key: 'blockedUserIds', size: 36, required: false, array: true },
    ],
    indexes: [{ key: 'userId_idx', type: 'unique', attributes: ['userId'] }],
  },
];
