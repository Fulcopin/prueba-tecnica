import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';

import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { TextareaModule } from 'primeng/textarea';
import { TableModule } from 'primeng/table';
import { TagModule } from 'primeng/tag';
import { ToastModule } from 'primeng/toast';
import { MessageService } from 'primeng/api';

import { EmailConfig, EmailMessage, EmailService, GmailStatus } from '../../../core/services/email';

type Severity = 'success' | 'info' | 'warn' | 'danger' | 'secondary' | 'contrast';

@Component({
  selector: 'app-email-inbox',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    ButtonModule,
    InputTextModule,
    TextareaModule,
    TableModule,
    TagModule,
    ToastModule,
  ],
  providers: [MessageService],
  templateUrl: './email-inbox.html',
  styleUrls: ['./email-inbox.scss'],
})
export class EmailInboxComponent implements OnInit {
  private emailService = inject(EmailService);
  private router = inject(Router);
  private messages = inject(MessageService);

  emails: EmailMessage[] = [];
  selectedEmail: EmailMessage | null = null;
  emailConfig: EmailConfig | null = null;
  gmailInfo: GmailStatus | null = null;
  gmailError = '';

  simulating = false;
  processingId: number | null = null;
  approvingId: number | null = null;
  syncingGmail = false;
  testingGmail = false;
  autoProcess = false;

  emailForm = {
    sender: 'cliente@demo.com',
    subject: 'Pedido de laptops',
    body: 'Hola, quiero 2 laptops para mi oficina. Gracias.',
  };

  ngOnInit(): void {
    this.loadEmails();
    this.loadConfig();
  }

  loadEmails(): void {
    this.emailService.list(50).subscribe({
      next: (data) => {
        this.emails = data;
        if (this.selectedEmail) {
          this.selectedEmail = data.find((e) => e.id === this.selectedEmail!.id) ?? null;
        }
      },
      error: () => this.toast('error', 'Correo', 'No se pudo cargar la bandeja.'),
    });
  }

  loadConfig(): void {
    this.emailService.config().subscribe({
      next: (config) => {
        this.emailConfig = config;
        if (config.mode === 'gmail' && config.gmail_configured) {
          this.testGmail(false);
        }
      },
      error: () => undefined,
    });
  }

  testGmail(notify = true): void {
    if (this.emailConfig?.mode !== 'gmail' || !this.emailConfig.gmail_configured) {
      if (notify) {
        this.toast('warn', 'Gmail', 'Configura EMAIL_MODE=gmail y las credenciales en backend-qph/.env.');
      }
      return;
    }
    this.testingGmail = true;
    this.emailService.gmailStatus().subscribe({
      next: (info) => {
        this.testingGmail = false;
        this.gmailInfo = info;
        this.gmailError = '';
        if (notify) {
          this.toast('success', 'Gmail conectado', `${info.emailAddress} · ${info.messagesTotal} mensajes`);
        }
      },
      error: (error) => {
        this.testingGmail = false;
        this.gmailInfo = null;
        this.gmailError = error?.error?.error ?? 'No se pudo autenticar con Gmail.';
        if (notify) {
          this.toast('error', 'Gmail', this.gmailError);
        }
      },
    });
  }

  syncGmail(): void {
    if (this.syncingGmail) return;
    if (this.emailConfig?.mode !== 'gmail' || !this.emailConfig.gmail_configured) {
      this.toast('warn', 'Gmail', 'Gmail no está configurado.');
      return;
    }
    this.syncingGmail = true;
    this.emailService.sync(10).subscribe({
      next: (result) => {
        this.syncingGmail = false;
        this.toast(
          'success',
          'Gmail sincronizado',
          `${result.new} nuevos · ${result.skipped} ya existían · ${result.fetched} leídos`
        );
        this.loadEmails();
      },
      error: (error) => {
        this.syncingGmail = false;
        this.toast('error', 'Gmail', error?.error?.error ?? 'No se pudo sincronizar la bandeja.');
      },
    });
  }

  simulateEmail(): void {
    if (!this.emailForm.sender || !this.emailForm.body || this.simulating) return;
    this.simulating = true;
    this.emailService.simulate({ ...this.emailForm }).subscribe({
      next: (email) => {
        this.simulating = false;
        this.emails = [email, ...this.emails];
        this.selectedEmail = email;
        this.toast('success', 'Correo recibido', `#${email.id} listo para procesar.`);
        if (this.autoProcess) {
          this.processEmail(email);
        }
      },
      error: (error) => {
        this.simulating = false;
        this.toast('error', 'Correo', error?.error?.error ?? 'No se pudo simular el correo.');
      },
    });
  }

  processEmail(email: EmailMessage): void {
    if (!this.canProcess(email) || this.processingId !== null) return;
    this.processingId = email.id;
    this.emailService.process(email.id).subscribe({
      next: (updated) => {
        this.processingId = null;
        this.selectedEmail = updated;
        this.emails = this.emails.map((e) => (e.id === updated.id ? updated : e));
        this.toast(
          updated.status === 'pendiente_aprobacion' ? 'success' : 'warn',
          updated.status === 'pendiente_aprobacion' ? 'Pedido validado' : 'Solicitud rechazada',
          updated.status === 'pendiente_aprobacion'
            ? 'Guardian aprobó la propuesta. Falta la aprobación humana para crear la venta.'
            : updated.error ?? 'El pedido no pasó las validaciones.'
        );
      },
      error: (error) => {
        this.processingId = null;
        this.toast('error', 'Agente de correo', error?.error?.error ?? 'No se pudo validar.');
      },
    });
  }

  approveEmail(email: EmailMessage): void {
    if (!this.canApprove(email) || this.approvingId !== null) return;
    const preview = this.preview(email);
    const total = preview?.total ? `$${Number(preview.total).toFixed(2)}` : 'el total propuesto';
    const detail = `Se creará la venta por ${total} y se descontará stock. ¿Aprobar?`;
    if (!window.confirm(detail)) return;

    this.approvingId = email.id;
    this.emailService.approve(email.id).subscribe({
      next: (updated) => {
        this.approvingId = null;
        this.selectedEmail = updated;
        this.emails = this.emails.map((e) => (e.id === updated.id ? updated : e));
        this.toast('success', 'Venta aprobada', `Venta #${updated.sale_id} registrada.`);
      },
      error: (error) => {
        this.approvingId = null;
        this.toast('error', 'Aprobación', error?.error?.error ?? 'No se pudo aprobar el pedido.');
      },
    });
  }

  rejectEmail(email: EmailMessage): void {
    if (!this.canApprove(email) || this.approvingId !== null) return;
    if (!window.confirm('¿Rechazar este pedido? No se creará la venta.')) return;
    this.approvingId = email.id;
    this.emailService.reject(email.id).subscribe({
      next: (updated) => {
        this.approvingId = null;
        this.selectedEmail = updated;
        this.emails = this.emails.map((e) => (e.id === updated.id ? updated : e));
        this.toast('warn', 'Pedido rechazado', 'No se creó la venta.');
      },
      error: (error) => {
        this.approvingId = null;
        this.toast('error', 'Rechazo', error?.error?.error ?? 'No se pudo rechazar.');
      },
    });
  }

  selectEmail(email: EmailMessage): void {
    this.selectedEmail = email;
  }

  canProcess(email: EmailMessage): boolean {
    return email.status === 'nuevo';
  }

  canApprove(email: EmailMessage): boolean {
    return email.status === 'pendiente_aprobacion';
  }

  preview(email: EmailMessage): any {
    return email.agent_trace?.preview ?? null;
  }

  statusSeverity(status: string | null): Severity {
    switch (status) {
      case 'respondido':
        return 'success';
      case 'rechazado':
      case 'error':
        return 'danger';
      case 'procesando':
        return 'warn';
      case 'pendiente_aprobacion':
        return 'warn';
      default:
        return 'info';
    }
  }

  guardianSeverity(status: string | null | undefined): Severity {
    switch (status) {
      case 'pass':
        return 'success';
      case 'warn':
        return 'warn';
      case 'block':
        return 'danger';
      default:
        return 'secondary';
    }
  }

  traceNodes(email: EmailMessage): string[] {
    const trace = email.agent_trace?.trace;
    return Array.isArray(trace) ? trace.map((t: any) => t.node).filter(Boolean) : [];
  }

  guardianChecks(email: EmailMessage): any[] {
    const checks = email.agent_trace?.guardian?.checks;
    return Array.isArray(checks) ? checks : [];
  }

  composer(email: EmailMessage): string {
    return email.agent_trace?.composer ?? 'template';
  }

  composerTokens(email: EmailMessage): number {
    return Number(email.agent_trace?.composerTokens ?? 0);
  }

  goProducts(): void {
    this.router.navigate(['/products']);
  }

  private toast(severity: 'success' | 'info' | 'warn' | 'error', summary: string, detail: string): void {
    this.messages.add({ severity, summary, detail, life: 4000 });
  }
}
