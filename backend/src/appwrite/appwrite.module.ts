import { Module } from '@nestjs/common';
import { AppwriteService } from './appwrite.service';
import { AppwriteProvisionService } from './appwrite.provision.service';
import { AppwriteMigrateService } from './appwrite.migrate.service';

@Module({
  providers: [AppwriteService, AppwriteProvisionService, AppwriteMigrateService],
  exports: [AppwriteService, AppwriteProvisionService, AppwriteMigrateService],
})
export class AppwriteModule {}
