import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';

import { ButtonModule } from 'primeng/button';
import { TableModule } from 'primeng/table';
import { TagModule } from 'primeng/tag';
import { ToastModule } from 'primeng/toast';
import { MessageService } from 'primeng/api';

import { Order, OrderService } from '../../../core/services/orders';

type Severity = 'success' | 'info' | 'warn' | 'danger' | 'secondary' | 'contrast';

@Component({
  selector: 'app-order-list',
  standalone: true,
  imports: [CommonModule, ButtonModule, TableModule, TagModule, ToastModule],
  providers: [MessageService],
  templateUrl: './order-list.html',
  styleUrls: ['./order-list.scss'],
})
export class OrderListComponent implements OnInit {
  private orders = inject(OrderService);
  private router = inject(Router);
  private messages = inject(MessageService);

  items: Order[] = [];
  selected: Order | null = null;
  loading = false;
  processingId: number | null = null;

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading = true;
    this.orders.list().subscribe({
      next: (items) => {
        this.items = items;
        this.loading = false;
        if (this.selected) {
          this.selected = items.find((o) => o.id === this.selected!.id) ?? null;
        }
      },
      error: () => {
        this.loading = false;
        this.toast('error', 'Órdenes', 'No se pudieron cargar las órdenes.');
      },
    });
  }

  select(order: Order): void {
    this.selected = order;
  }

  approve(order: Order): void {
    if (!this.canApprove(order) || this.processingId !== null) return;
    if (!window.confirm(`¿Aprobar la orden #${order.id} por $${Number(order.total).toFixed(2)}?`)) return;
    this.processingId = order.id;
    this.orders.approve(order.id).subscribe({
      next: (updated) => {
        this.processingId = null;
        this.replace(updated);
        this.selected = updated;
        this.toast('success', 'Orden aprobada', `Venta #${updated.saleId} generada.`);
      },
      error: (error) => {
        this.processingId = null;
        this.toast('error', 'Aprobación', error?.error?.error ?? 'No se pudo aprobar.');
      },
    });
  }

  reject(order: Order): void {
    if (!this.canApprove(order) || this.processingId !== null) return;
    if (!window.confirm(`¿Rechazar la orden #${order.id}?`)) return;
    this.processingId = order.id;
    this.orders.reject(order.id).subscribe({
      next: (updated) => {
        this.processingId = null;
        this.replace(updated);
        this.selected = updated;
        this.toast('warn', 'Orden rechazada', 'No se creó venta.');
      },
      error: (error) => {
        this.processingId = null;
        this.toast('error', 'Rechazo', error?.error?.error ?? 'No se pudo rechazar.');
      },
    });
  }

  canApprove(order: Order): boolean {
    return order.status === 'PENDIENTE_APROBACION';
  }

  statusSeverity(status: string): Severity {
    switch (status) {
      case 'EN_ERP':
      case 'APROBADA':
        return 'success';
      case 'RECHAZADA':
        return 'danger';
      case 'PENDIENTE_APROBACION':
        return 'warn';
      default:
        return 'secondary';
    }
  }

  money(value: number): string {
    return new Intl.NumberFormat('es-EC', {
      style: 'currency',
      currency: 'USD',
      minimumFractionDigits: 2,
    }).format(Number(value ?? 0));
  }

  goProducts(): void {
    this.router.navigate(['/products']);
  }

  goEmails(): void {
    this.router.navigate(['/emails']);
  }

  goSale(): void {
    this.router.navigate(['/sales/new']);
  }

  private replace(updated: Order): void {
    this.items = this.items.map((o) => (o.id === updated.id ? updated : o));
  }

  private toast(severity: 'success' | 'info' | 'warn' | 'error', summary: string, detail: string): void {
    this.messages.add({ severity, summary, detail, life: 4000 });
  }
}
