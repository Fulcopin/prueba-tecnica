import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

export interface EmailMessage {
  id: number;
  gmail_id: string | null;
  source: string;
  sender: string;
  subject: string;
  body: string;
  status: string;
  received_at: string;
  processed_at: string | null;
  sale_id: number | null;
  reply_subject: string | null;
  reply_body: string | null;
  reply_mode: string | null;
  guardian_status: string | null;
  agent_trace: any;
  error: string | null;
}

export interface EmailConfig {
  mode: string;
  gmail_configured: boolean;
  smtp_configured: boolean;
}

export interface GmailStatus {
  connected: boolean;
  emailAddress: string;
  messagesTotal: number;
  threadsTotal: number;
}

@Injectable({ providedIn: 'root' })
export class EmailService {
  private readonly apiUrl = 'http://localhost:8080/api/emails';

  constructor(private http: HttpClient) {}

  list(limit = 50): Observable<EmailMessage[]> {
    return this.http.get<EmailMessage[]>(`${this.apiUrl}?limit=${limit}`);
  }

  config(): Observable<EmailConfig> {
    return this.http.get<EmailConfig>(`${this.apiUrl}/config`);
  }

  gmailStatus(): Observable<GmailStatus> {
    return this.http.get<GmailStatus>(`${this.apiUrl}/gmail/status`);
  }

  sync(limit = 10): Observable<{ fetched: number; new: number; skipped: number; mode: string }> {
    return this.http.post<{ fetched: number; new: number; skipped: number; mode: string }>(
      `${this.apiUrl}/sync?limit=${limit}`,
      {}
    );
  }

  simulate(payload: { sender: string; subject: string; body: string }): Observable<EmailMessage> {
    return this.http.post<EmailMessage>(`${this.apiUrl}/simulate`, payload);
  }

  process(id: number): Observable<EmailMessage> {
    return this.http.post<EmailMessage>(`${this.apiUrl}/${id}/process`, {});
  }

  approve(id: number): Observable<EmailMessage> {
    return this.http.post<EmailMessage>(`${this.apiUrl}/${id}/approve`, {});
  }

  reject(id: number): Observable<EmailMessage> {
    return this.http.post<EmailMessage>(`${this.apiUrl}/${id}/reject`, {});
  }
}
