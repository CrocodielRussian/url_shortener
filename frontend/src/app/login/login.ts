import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { AuthService } from '../services/auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './login.html',
  styleUrl: './login.css'
})
export class LoginComponent {
  constructor(private readonly authService: AuthService) {}

  onLogin(): void {
    void this.authService.login();
  }

  onRegister(): void {
    void this.authService.register();
  }
}
