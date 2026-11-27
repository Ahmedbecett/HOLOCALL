// Common DTOs used across modules

export class PaginationDto {
  page?: number = 1;
  limit?: number = 20;
  sortBy?: string = 'createdAt';
  sortOrder?: 'asc' | 'desc' = 'desc';
}

export class PaginationMeta {
  total: number;
  page: number;
  limit: number;
  totalPages: number;
  hasNextPage: boolean;
  hasPreviousPage: boolean;
}

export class PaginatedResponse<T> {
  items: T[];
  meta: PaginationMeta;
}
