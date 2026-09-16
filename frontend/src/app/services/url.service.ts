import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';

import { environment } from '../../environments/environment';
import { ShortenResponse, UrlMapping, UrlApiResponse } from './auth';

@Injectable({
  providedIn: 'root'
})
export class UrlService {
  private readonly apiUrl = `${environment.apiUrl}/api/url`;

  constructor(private readonly http: HttpClient) {}

  shortenUrl(url: string): Observable<UrlMapping> {
    return this.http
      .post<ShortenResponse>(this.apiUrl, { url })
      .pipe(map(response => this.toUrlMapping(response)));
  }

  getUserUrls(): Observable<UrlMapping[]> {
    return this.http
      .get<UrlApiResponse[]>(`${this.apiUrl}/my`)
      .pipe(map(response => response.map(item => this.toUrlMapping(item))));
  }

  deleteUrl(id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${id}`);
  }

  clearUrls(): Observable<void> {
    return this.http.delete<void>(this.apiUrl);
  }

  private toUrlMapping(response: UrlApiResponse): UrlMapping {
    return {
      id: response.id,
      shortCode: this.extractShortCode(response.shortUrl),
      shortUrl: response.shortUrl,
      originalUrl: response.longUrl
    };
  }

  private extractShortCode(shortUrl: string): string {
    return shortUrl.split('/').filter(Boolean).pop() ?? shortUrl;
  }
}
