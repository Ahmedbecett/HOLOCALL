import { PrismaClient, AccountStatus } from '@prisma/client';
import * as argon2 from 'argon2';

const prisma = new PrismaClient();

async function main() {
  console.log('🌱 Seeding database...');

  // Create admin user
  const adminPassword = await argon2.hash('Admin123!', {
    type: argon2.argon2id,
  });

  const admin = await prisma.user.upsert({
    where: { email: 'admin@holocall.app' },
    update: {},
    create: {
      email: 'admin@holocall.app',
      username: 'admin',
      passwordHash: adminPassword,
      displayName: 'HOLOCALL Admin',
      accountStatus: AccountStatus.ACTIVE,
      emailVerified: true,
      profile: {
        create: {
          bio: 'System Administrator',
          language: 'en',
        },
      },
    },
  });

  console.log(`✅ Created admin user: ${admin.email}`);

  // Create test user 1
  const user1Password = await argon2.hash('Test1234!', {
    type: argon2.argon2id,
  });

  const user1 = await prisma.user.upsert({
    where: { email: 'ahmed@test.com' },
    update: {},
    create: {
      email: 'ahmed@test.com',
      username: 'ahmed',
      passwordHash: user1Password,
      displayName: 'Ahmed',
      accountStatus: AccountStatus.ACTIVE,
      emailVerified: true,
      profile: {
        create: {
          bio: 'Digital human enthusiast',
          countryCode: 'DZ',
          language: 'ar',
        },
      },
    },
  });

  console.log(`✅ Created test user: ${user1.email}`);

  // Create test user 2
  const user2Password = await argon2.hash('Test1234!', {
    type: argon2.argon2id,
  });

  const user2 = await prisma.user.upsert({
    where: { email: 'sara@test.com' },
    update: {},
    create: {
      email: 'sara@test.com',
      username: 'sara',
      passwordHash: user2Password,
      displayName: 'Sara',
      accountStatus: AccountStatus.ACTIVE,
      emailVerified: true,
      profile: {
        create: {
          bio: 'Love 3D avatars',
          countryCode: 'US',
          language: 'en',
        },
      },
    },
  });

  console.log(`✅ Created test user: ${user2.email}`);

  // Create friendship between test users
  await prisma.friendship.create({
    data: {
      requesterId: user1.id,
      receiverId: user2.id,
      status: 'ACCEPTED',
    },
  });

  console.log('✅ Created friendship between Ahmed and Sara');

  // Create subscription for admin
  await prisma.subscription.create({
    data: {
      userId: admin.id,
      planId: 'CREATOR',
      status: 'ACTIVE',
      startsAt: new Date(),
      expiresAt: new Date(Date.now() + 365 * 24 * 60 * 60 * 1000),
    },
  });

  console.log('✅ Created admin subscription');

  console.log('🎉 Seeding completed!');
}

main()
  .catch((e) => {
    console.error(e);
    process.exit(1);
  })
  .finally(async () => {
    await prisma.$disconnect();
  });
