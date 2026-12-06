/* eslint-disable */
// AUTO-GENERATED from backend/prisma/schema.prisma by scripts/generate-schema-manifest.cjs
// DO NOT EDIT MANUALLY — regenerated automatically on every `npm run build`.

export interface SchemaColumnSpec {
  name: string;
  pgType: string;
  nullable: boolean;
  defaultSql: string | null;
  isPrimaryKey: boolean;
  isUnique: boolean;
}

export interface SchemaIndexSpec {
  name: string;
  table: string;
  columns: string[];
  unique: boolean;
}

export interface SchemaForeignKeySpec {
  name: string;
  table: string;
  columns: string[];
  refTable: string;
  refColumns: string[];
  onDelete: string;
}

export interface SchemaTableSpec {
  name: string;
  columns: SchemaColumnSpec[];
  indexes: SchemaIndexSpec[];
  foreignKeys: SchemaForeignKeySpec[];
}

export const SCHEMA_HASH = "d160c90c15c31ea0";

export const SCHEMA_ENUMS: Record<string, string[]> = {
  "AccountStatus": [
    "ACTIVE",
    "SUSPENDED",
    "DEACTIVATED",
    "PENDING_VERIFICATION",
    "DELETED"
  ],
  "FriendshipStatus": [
    "PENDING",
    "ACCEPTED",
    "REJECTED",
    "BLOCKED"
  ],
  "CallType": [
    "AUDIO",
    "VIDEO",
    "HOLOGRAM"
  ],
  "CallStatus": [
    "INITIATED",
    "RINGING",
    "CONNECTED",
    "ENDED",
    "MISSED",
    "REJECTED",
    "FAILED"
  ],
  "EndReason": [
    "NORMAL",
    "TIMEOUT",
    "NETWORK_ERROR",
    "USER_ENDED",
    "SYSTEM_ENDED"
  ],
  "MessageType": [
    "TEXT",
    "IMAGE",
    "FILE",
    "AUDIO",
    "LOCATION",
    "SYSTEM"
  ],
  "NotificationType": [
    "INCOMING_CALL",
    "MISSED_CALL",
    "FRIEND_REQUEST",
    "MESSAGE",
    "AVATAR_COMPLETE",
    "AVATAR_FAILED",
    "SYSTEM"
  ],
  "AvatarProcessingStatus": [
    "PENDING",
    "UPLOADING",
    "PROCESSING",
    "RIGGING",
    "OPTIMIZING",
    "COMPLETED",
    "FAILED",
    "CANCELLED"
  ],
  "AvatarAssetType": [
    "MODEL_GLB",
    "PREVIEW_IMAGE",
    "TEXTURE",
    "ANIMATION",
    "THUMBNAIL"
  ],
  "QualityLevel": [
    "LOW",
    "MEDIUM",
    "HIGH"
  ],
  "SubscriptionPlan": [
    "FREE",
    "PLUS",
    "CREATOR"
  ],
  "SubscriptionStatus": [
    "ACTIVE",
    "EXPIRED",
    "CANCELLED",
    "PAST_DUE"
  ],
  "ReportStatus": [
    "PENDING",
    "REVIEWED",
    "RESOLVED",
    "DISMISSED"
  ],
  "ReportType": [
    "IMPERSONATION",
    "HARASSMENT",
    "INAPPROPRIATE_CONTENT",
    "SPAM",
    "OTHER"
  ],
  "DevicePlatform": [
    "ANDROID",
    "IOS",
    "WEB"
  ],
  "ConversationType": [
    "DIRECT",
    "GROUP"
  ],
  "RecordingStatus": [
    "RECORDING",
    "SAVED",
    "ARCHIVED",
    "FAILED"
  ]
};

export const SCHEMA_TABLES: SchemaTableSpec[] = [
  {
    "name": "users",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "username",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": true
      },
      {
        "name": "email",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": true
      },
      {
        "name": "password_hash",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "phone",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": true
      },
      {
        "name": "display_name",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "account_status",
        "pgType": "\"AccountStatus\"",
        "nullable": false,
        "defaultSql": "'ACTIVE'::\"AccountStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "email_verified",
        "pgType": "BOOLEAN",
        "nullable": false,
        "defaultSql": "false",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "date_of_birth",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "deleted_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "last_seen_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "users_username_key",
        "table": "users",
        "columns": [
          "username"
        ],
        "unique": true
      },
      {
        "name": "users_email_key",
        "table": "users",
        "columns": [
          "email"
        ],
        "unique": true
      },
      {
        "name": "users_phone_key",
        "table": "users",
        "columns": [
          "phone"
        ],
        "unique": true
      },
      {
        "name": "users_username_idx",
        "table": "users",
        "columns": [
          "username"
        ],
        "unique": false
      },
      {
        "name": "users_email_idx",
        "table": "users",
        "columns": [
          "email"
        ],
        "unique": false
      },
      {
        "name": "users_account_status_idx",
        "table": "users",
        "columns": [
          "account_status"
        ],
        "unique": false
      },
      {
        "name": "users_created_at_idx",
        "table": "users",
        "columns": [
          "created_at"
        ],
        "unique": false
      }
    ],
    "foreignKeys": []
  },
  {
    "name": "profiles",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": true
      },
      {
        "name": "bio",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "profile_image_key",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "country_code",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "language",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": "'en'",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "privacy_settings",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": "'{}'::jsonb",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "profiles_user_id_key",
        "table": "profiles",
        "columns": [
          "user_id"
        ],
        "unique": true
      }
    ],
    "foreignKeys": [
      {
        "name": "profiles_user_id_fkey",
        "table": "profiles",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "avatars",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": true
      },
      {
        "name": "model_storage_key",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "preview_storage_key",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "model_version",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "quality_level",
        "pgType": "\"QualityLevel\"",
        "nullable": false,
        "defaultSql": "'MEDIUM'::\"QualityLevel\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "processing_status",
        "pgType": "\"AvatarProcessingStatus\"",
        "nullable": false,
        "defaultSql": "'PENDING'::\"AvatarProcessingStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "consent_version",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "is_temporary",
        "pgType": "BOOLEAN",
        "nullable": false,
        "defaultSql": "false",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "customization",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": "'{}'::jsonb",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "avatars_user_id_key",
        "table": "avatars",
        "columns": [
          "user_id"
        ],
        "unique": true
      }
    ],
    "foreignKeys": [
      {
        "name": "avatars_user_id_fkey",
        "table": "avatars",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "avatar_assets",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "avatar_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "asset_type",
        "pgType": "\"AvatarAssetType\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "storage_key",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "file_size",
        "pgType": "INTEGER",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "checksum",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "metadata",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": "'{}'::jsonb",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "avatar_assets_avatar_id_idx",
        "table": "avatar_assets",
        "columns": [
          "avatar_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "avatar_assets_avatar_id_fkey",
        "table": "avatar_assets",
        "columns": [
          "avatar_id"
        ],
        "refTable": "avatars",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "avatar_jobs",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "provider",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "provider_job_id",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "job_status",
        "pgType": "\"AvatarProcessingStatus\"",
        "nullable": false,
        "defaultSql": "'PENDING'::\"AvatarProcessingStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "error_code",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "error_message",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "input_files",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": "'[]'::jsonb",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "output_key",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "started_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "completed_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "avatar_jobs_user_id_idx",
        "table": "avatar_jobs",
        "columns": [
          "user_id"
        ],
        "unique": false
      },
      {
        "name": "avatar_jobs_job_status_idx",
        "table": "avatar_jobs",
        "columns": [
          "job_status"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "avatar_jobs_user_id_fkey",
        "table": "avatar_jobs",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "friendships",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "requester_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "receiver_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "status",
        "pgType": "\"FriendshipStatus\"",
        "nullable": false,
        "defaultSql": "'PENDING'::\"FriendshipStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "friendships_requester_id_receiver_id_key",
        "table": "friendships",
        "columns": [
          "requester_id",
          "receiver_id"
        ],
        "unique": true
      },
      {
        "name": "friendships_requester_id_status_idx",
        "table": "friendships",
        "columns": [
          "requester_id",
          "status"
        ],
        "unique": false
      },
      {
        "name": "friendships_receiver_id_status_idx",
        "table": "friendships",
        "columns": [
          "receiver_id",
          "status"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "friendships_requester_id_fkey",
        "table": "friendships",
        "columns": [
          "requester_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      },
      {
        "name": "friendships_receiver_id_fkey",
        "table": "friendships",
        "columns": [
          "receiver_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "calls",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "caller_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "receiver_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "call_type",
        "pgType": "\"CallType\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "status",
        "pgType": "\"CallStatus\"",
        "nullable": false,
        "defaultSql": "'INITIATED'::\"CallStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "started_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "answered_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "ended_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "end_reason",
        "pgType": "\"EndReason\"",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "calls_caller_id_idx",
        "table": "calls",
        "columns": [
          "caller_id"
        ],
        "unique": false
      },
      {
        "name": "calls_receiver_id_idx",
        "table": "calls",
        "columns": [
          "receiver_id"
        ],
        "unique": false
      },
      {
        "name": "calls_status_idx",
        "table": "calls",
        "columns": [
          "status"
        ],
        "unique": false
      },
      {
        "name": "calls_created_at_idx",
        "table": "calls",
        "columns": [
          "created_at"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "calls_caller_id_fkey",
        "table": "calls",
        "columns": [
          "caller_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      },
      {
        "name": "calls_receiver_id_fkey",
        "table": "calls",
        "columns": [
          "receiver_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      }
    ]
  },
  {
    "name": "call_sessions",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "call_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "session_token_hash",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "signaling_data",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": "'{}'::jsonb",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "connection_state",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": "'new'",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "expires_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "call_sessions_call_id_idx",
        "table": "call_sessions",
        "columns": [
          "call_id"
        ],
        "unique": false
      },
      {
        "name": "call_sessions_session_token_hash_idx",
        "table": "call_sessions",
        "columns": [
          "session_token_hash"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "call_sessions_call_id_fkey",
        "table": "call_sessions",
        "columns": [
          "call_id"
        ],
        "refTable": "calls",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      },
      {
        "name": "call_sessions_user_id_fkey",
        "table": "call_sessions",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      }
    ]
  },
  {
    "name": "phone_otps",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "phone",
        "pgType": "VARCHAR(20)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "code_hash",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "attempts",
        "pgType": "INTEGER",
        "nullable": false,
        "defaultSql": "0",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "expires_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "consumed_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "phone_otps_phone_created_at_idx",
        "table": "phone_otps",
        "columns": [
          "phone",
          "created_at"
        ],
        "unique": false
      }
    ],
    "foreignKeys": []
  },
  {
    "name": "conversations",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "conversation_type",
        "pgType": "\"ConversationType\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [],
    "foreignKeys": []
  },
  {
    "name": "conversation_members",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "conversation_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "joined_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "last_read_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "pinned_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "conversation_members_conversation_id_user_id_key",
        "table": "conversation_members",
        "columns": [
          "conversation_id",
          "user_id"
        ],
        "unique": true
      }
    ],
    "foreignKeys": [
      {
        "name": "conversation_members_conversation_id_fkey",
        "table": "conversation_members",
        "columns": [
          "conversation_id"
        ],
        "refTable": "conversations",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      },
      {
        "name": "conversation_members_user_id_fkey",
        "table": "conversation_members",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      }
    ]
  },
  {
    "name": "member_nicknames",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "conversation_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "setter_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "target_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "nickname",
        "pgType": "VARCHAR(60)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "member_nicknames_conversation_id_setter_id_target_id_key",
        "table": "member_nicknames",
        "columns": [
          "conversation_id",
          "setter_id",
          "target_id"
        ],
        "unique": true
      },
      {
        "name": "member_nicknames_conversation_id_idx",
        "table": "member_nicknames",
        "columns": [
          "conversation_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "member_nicknames_conversation_id_fkey",
        "table": "member_nicknames",
        "columns": [
          "conversation_id"
        ],
        "refTable": "conversations",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "messages",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "conversation_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "sender_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "message_type",
        "pgType": "\"MessageType\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "encrypted_payload",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "media_storage_key",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "status",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": "'sent'",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "scheduled_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "read_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "deleted_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "messages_conversation_id_created_at_idx",
        "table": "messages",
        "columns": [
          "conversation_id",
          "created_at"
        ],
        "unique": false
      },
      {
        "name": "messages_sender_id_idx",
        "table": "messages",
        "columns": [
          "sender_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "messages_sender_id_fkey",
        "table": "messages",
        "columns": [
          "sender_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      },
      {
        "name": "messages_conversation_id_fkey",
        "table": "messages",
        "columns": [
          "conversation_id"
        ],
        "refTable": "conversations",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "rooms",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "name",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "topic",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "host_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "is_active",
        "pgType": "BOOLEAN",
        "nullable": false,
        "defaultSql": "true",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "max_speakers",
        "pgType": "INTEGER",
        "nullable": false,
        "defaultSql": "8",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "ended_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "rooms_host_id_idx",
        "table": "rooms",
        "columns": [
          "host_id"
        ],
        "unique": false
      },
      {
        "name": "rooms_is_active_idx",
        "table": "rooms",
        "columns": [
          "is_active"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "rooms_host_id_fkey",
        "table": "rooms",
        "columns": [
          "host_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      }
    ]
  },
  {
    "name": "room_participants",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "room_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "role",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": "'listener'",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "muted",
        "pgType": "BOOLEAN",
        "nullable": false,
        "defaultSql": "false",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "joined_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "left_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "room_participants_room_id_user_id_key",
        "table": "room_participants",
        "columns": [
          "room_id",
          "user_id"
        ],
        "unique": true
      },
      {
        "name": "room_participants_room_id_idx",
        "table": "room_participants",
        "columns": [
          "room_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "room_participants_room_id_fkey",
        "table": "room_participants",
        "columns": [
          "room_id"
        ],
        "refTable": "rooms",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      },
      {
        "name": "room_participants_user_id_fkey",
        "table": "room_participants",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      }
    ]
  },
  {
    "name": "password_reset_codes",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "code_hash",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "expires_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "used_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "password_reset_codes_user_id_idx",
        "table": "password_reset_codes",
        "columns": [
          "user_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "password_reset_codes_user_id_fkey",
        "table": "password_reset_codes",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "media",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "owner_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "kind",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "mime",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "size",
        "pgType": "INTEGER",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "data",
        "pgType": "BYTEA",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "media_owner_id_idx",
        "table": "media",
        "columns": [
          "owner_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "media_owner_id_fkey",
        "table": "media",
        "columns": [
          "owner_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "devices",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "device_id",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": true
      },
      {
        "name": "platform",
        "pgType": "\"DevicePlatform\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "push_token",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "device_name",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "device_model",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "last_seen_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "devices_device_id_key",
        "table": "devices",
        "columns": [
          "device_id"
        ],
        "unique": true
      },
      {
        "name": "devices_user_id_idx",
        "table": "devices",
        "columns": [
          "user_id"
        ],
        "unique": false
      },
      {
        "name": "devices_device_id_idx",
        "table": "devices",
        "columns": [
          "device_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "devices_user_id_fkey",
        "table": "devices",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "blocks",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "blocker_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "blocked_user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "blocks_blocker_id_blocked_user_id_key",
        "table": "blocks",
        "columns": [
          "blocker_id",
          "blocked_user_id"
        ],
        "unique": true
      }
    ],
    "foreignKeys": [
      {
        "name": "blocks_blocker_id_fkey",
        "table": "blocks",
        "columns": [
          "blocker_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      },
      {
        "name": "blocks_blocked_user_id_fkey",
        "table": "blocks",
        "columns": [
          "blocked_user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "reports",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "reporter_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "reported_user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "report_type",
        "pgType": "\"ReportType\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "description",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "status",
        "pgType": "\"ReportStatus\"",
        "nullable": false,
        "defaultSql": "'PENDING'::\"ReportStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "reviewed_by",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "reviewed_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "reports_reporter_id_idx",
        "table": "reports",
        "columns": [
          "reporter_id"
        ],
        "unique": false
      },
      {
        "name": "reports_reported_user_id_idx",
        "table": "reports",
        "columns": [
          "reported_user_id"
        ],
        "unique": false
      },
      {
        "name": "reports_status_idx",
        "table": "reports",
        "columns": [
          "status"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "reports_reporter_id_fkey",
        "table": "reports",
        "columns": [
          "reporter_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      },
      {
        "name": "reports_reported_user_id_fkey",
        "table": "reports",
        "columns": [
          "reported_user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      }
    ]
  },
  {
    "name": "notifications",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "notification_type",
        "pgType": "\"NotificationType\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "title",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "body",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "payload",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": "'{}'::jsonb",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "read_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "notifications_user_id_read_at_idx",
        "table": "notifications",
        "columns": [
          "user_id",
          "read_at"
        ],
        "unique": false
      },
      {
        "name": "notifications_created_at_idx",
        "table": "notifications",
        "columns": [
          "created_at"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "notifications_user_id_fkey",
        "table": "notifications",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "subscriptions",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "plan_id",
        "pgType": "\"SubscriptionPlan\"",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "status",
        "pgType": "\"SubscriptionStatus\"",
        "nullable": false,
        "defaultSql": "'ACTIVE'::\"SubscriptionStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "starts_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "expires_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "updated_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": "CURRENT_TIMESTAMP",
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "subscriptions_user_id_idx",
        "table": "subscriptions",
        "columns": [
          "user_id"
        ],
        "unique": false
      },
      {
        "name": "subscriptions_status_idx",
        "table": "subscriptions",
        "columns": [
          "status"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "subscriptions_user_id_fkey",
        "table": "subscriptions",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "admin_audit_logs",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "performer_id",
        "pgType": "UUID",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "target_id",
        "pgType": "UUID",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "action",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "resource",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "details",
        "pgType": "JSONB",
        "nullable": false,
        "defaultSql": "'{}'::jsonb",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "ip_address",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "admin_audit_logs_performer_id_idx",
        "table": "admin_audit_logs",
        "columns": [
          "performer_id"
        ],
        "unique": false
      },
      {
        "name": "admin_audit_logs_target_id_idx",
        "table": "admin_audit_logs",
        "columns": [
          "target_id"
        ],
        "unique": false
      },
      {
        "name": "admin_audit_logs_action_idx",
        "table": "admin_audit_logs",
        "columns": [
          "action"
        ],
        "unique": false
      },
      {
        "name": "admin_audit_logs_created_at_idx",
        "table": "admin_audit_logs",
        "columns": [
          "created_at"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "admin_audit_logs_performer_id_fkey",
        "table": "admin_audit_logs",
        "columns": [
          "performer_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      },
      {
        "name": "admin_audit_logs_target_id_fkey",
        "table": "admin_audit_logs",
        "columns": [
          "target_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "RESTRICT"
      }
    ]
  },
  {
    "name": "moments",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "kind",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": "'TEXT'",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "text",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "media_id",
        "pgType": "UUID",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "audience",
        "pgType": "TEXT",
        "nullable": false,
        "defaultSql": "'FRIENDS'",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "expires_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "moments_user_id_idx",
        "table": "moments",
        "columns": [
          "user_id"
        ],
        "unique": false
      },
      {
        "name": "moments_expires_at_idx",
        "table": "moments",
        "columns": [
          "expires_at"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "moments_user_id_fkey",
        "table": "moments",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "recordings",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "call_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "user_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "title",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "status",
        "pgType": "\"RecordingStatus\"",
        "nullable": false,
        "defaultSql": "'RECORDING'::\"RecordingStatus\"",
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "s3_key",
        "pgType": "TEXT",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "duration_sec",
        "pgType": "INTEGER",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "started_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "ended_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": true,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "created_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "recordings_user_id_idx",
        "table": "recordings",
        "columns": [
          "user_id"
        ],
        "unique": false
      },
      {
        "name": "recordings_call_id_idx",
        "table": "recordings",
        "columns": [
          "call_id"
        ],
        "unique": false
      }
    ],
    "foreignKeys": [
      {
        "name": "recordings_call_id_fkey",
        "table": "recordings",
        "columns": [
          "call_id"
        ],
        "refTable": "calls",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      },
      {
        "name": "recordings_user_id_fkey",
        "table": "recordings",
        "columns": [
          "user_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  },
  {
    "name": "moment_views",
    "columns": [
      {
        "name": "id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": true,
        "isUnique": false
      },
      {
        "name": "moment_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "viewer_id",
        "pgType": "UUID",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      },
      {
        "name": "viewed_at",
        "pgType": "TIMESTAMP(3)",
        "nullable": false,
        "defaultSql": null,
        "isPrimaryKey": false,
        "isUnique": false
      }
    ],
    "indexes": [
      {
        "name": "moment_views_viewer_id_idx",
        "table": "moment_views",
        "columns": [
          "viewer_id"
        ],
        "unique": false
      },
      {
        "name": "moment_views_moment_id_viewer_id_key",
        "table": "moment_views",
        "columns": [
          "moment_id",
          "viewer_id"
        ],
        "unique": true
      }
    ],
    "foreignKeys": [
      {
        "name": "moment_views_moment_id_fkey",
        "table": "moment_views",
        "columns": [
          "moment_id"
        ],
        "refTable": "moments",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      },
      {
        "name": "moment_views_viewer_id_fkey",
        "table": "moment_views",
        "columns": [
          "viewer_id"
        ],
        "refTable": "users",
        "refColumns": [
          "id"
        ],
        "onDelete": "CASCADE"
      }
    ]
  }
];
