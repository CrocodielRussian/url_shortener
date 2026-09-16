export interface ShortenRequest {
  url: string;
}

/**
 * Response returned by the Spring Boot backend.
 */
export interface UrlApiResponse {
  id: number;
  shortUrl: string;
  longUrl: string;
  createdAt?: string;
  clickCount?: number;
}

/**
 * UI model used by the Angular application.
 */
export interface UrlMapping {
  id: number;
  shortCode: string;
  shortUrl: string;
  originalUrl: string;
  createdAt?: string;
  clickCount?: number;
}

export type ShortenResponse = UrlApiResponse;
