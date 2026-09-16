import { Injectable, inject } from '@angular/core';
import Keycloak from 'keycloak-js';

export interface User {
  id: string;
  username: string;
}

@Injectable({
  providedIn: 'root'
})
export class AuthService {
  private readonly keycloak = inject(Keycloak);

  login(): Promise<void> {
    return this.keycloak.login({ redirectUri: `${window.location.origin}/main` });
  }

  register(): Promise<void> {
    return this.keycloak.register({ redirectUri: `${window.location.origin}/main` });
  }

  logout(): void {
    void this.keycloak.logout({ redirectUri: `${window.location.origin}/login` });
  }

  isAuthenticated(): boolean {
    return this.keycloak.authenticated ?? false;
  }

  get currentUser(): User | null {
    const token = this.keycloak.tokenParsed;
    const username = token?.['preferred_username'] ?? token?.['email'] ?? token?.['sub'];

    return token?.['sub'] && username
      ? { id: String(token['sub']), username: String(username) }
      : null;
  }
}
