import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { ButtonModule } from 'primeng/button';
import { SelectModule } from 'primeng/select';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import { TextareaModule } from 'primeng/textarea';
import { TagModule } from 'primeng/tag';
import { ToastModule } from 'primeng/toast';
import { MessageService } from 'primeng/api';

import { ProductService } from '../../../core/services/product';
import { Product } from '../../../shared/models/product.model';
import { SaleResponse, SaleService } from '../../../core/services/sale';
import { McpService } from '../../../core/services/mcp';
import { EmailMessage, EmailService } from '../../../core/services/email';
import { StockAnswer, StockAssistantService } from '../../../core/services/stock-assistant';

type Mode = 'manual' | 'email' | 'test';

interface SaleTestResult {
  ok: boolean;
  status: number | string;
  message: string;
  sale?: SaleResponse;
}

@Component({
  selector: 'app-sale-form',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    ButtonModule,
    SelectModule,
    InputNumberModule,
    InputTextModule,
    TextareaModule,
    TagModule,
    ToastModule,
  ],
  providers: [MessageService],
  templateUrl: './sale-form.html',
  styleUrls: ['./sale-form.scss'],
})
export class SaleFormComponent implements OnInit {
  private productService = inject(ProductService);
  private saleService = inject(SaleService);
  private mcp = inject(McpService);
  private emailService = inject(EmailService);
  private assistant = inject(StockAssistantService);
  private router = inject(Router);
  private messages = inject(MessageService);

  mode: Mode = 'manual';
  products: Product[] = [];
  selectedProduct: Product | null = null;
  quantity = 1;
  loading = false;
  saving = false;
  result: SaleResponse | null = null;
  errorMessage = '';

  pendingEmails: EmailMessage[] = [];
  selectedEmail: EmailMessage | null = null;
  emailLoading = false;
  approvingEmail = false;
  emailApprovedMessage = '';

  mcpStock: any = null;
  mcpLoading = false;
  mcpError = '';

  assistantQuestion = '¿Cuántas unidades quedan y alcanzan para esta venta?';
  assistantAnswer: StockAnswer | null = null;
  assistantLoading = false;

  testResults: SaleTestResult[] = [];
  testingSales = false;

  ngOnInit(): void {
    this.loadProducts();
    this.loadPendingEmails();
  }

  loadProducts(): void {
    this.loading = true;
    this.productService.getAll().subscribe({
      next: (products) => {
        this.products = products.filter((p) => (p.stock ?? 0) > 0);
        if (!this.selectedProduct && this.products.length) {
          this.selectedProduct = this.products[0];
        }
        if (this.selectedProduct) {
          this.selectedProduct =
            this.products.find((p) => p.id === this.selectedProduct!.id) ?? null;
          this.clampQuantity();
        }
        this.loading = false;
        this.checkMcpStock();
      },
      error: () => {
        this.loading = false;
        this.errorMessage = 'No se pudieron cargar los productos.';
      },
    });
  }

  loadPendingEmails(): void {
    this.emailLoading = true;
    this.emailService.list(100).subscribe({
      next: (emails) => {
        this.pendingEmails = emails.filter((e) => e.status === 'pendiente_aprobacion');
        this.emailLoading = false;
        if (this.selectedEmail) {
          this.selectedEmail =
            this.pendingEmails.find((e) => e.id === this.selectedEmail!.id) ?? null;
        }
      },
      error: () => {
        this.emailLoading = false;
      },
    });
  }

  setMode(mode: Mode): void {
    this.mode = mode;
    if (mode === 'email') {
      this.loadPendingEmails();
    }
    if (mode === 'manual') {
      this.checkMcpStock();
    }
  }

  onProductChange(): void {
    this.result = null;
    this.errorMessage = '';
    this.assistantAnswer = null;
    this.clampQuantity();
    this.checkMcpStock();
  }

  clampQuantity(): void {
    const stock = this.selectedProduct?.stock ?? 0;
    if (stock <= 0) {
      this.quantity = 1;
      return;
    }
    if (!this.quantity || this.quantity < 1) this.quantity = 1;
    if (this.quantity > stock) this.quantity = stock;
  }

  get maxQuantity(): number {
    return this.selectedProduct?.stock ?? 1;
  }

  get subtotal(): number {
    return Number(((this.selectedProduct?.precio ?? 0) * this.quantity).toFixed(2));
  }

  get iva(): number {
    return Number((this.subtotal * 0.15).toFixed(2));
  }

  get total(): number {
    return Number((this.subtotal + this.iva).toFixed(2));
  }

  get canSave(): boolean {
    return !!this.selectedProduct && this.quantity >= 1 && this.quantity <= this.maxQuantity && !this.saving;
  }

  get emailPreview(): any {
    return this.selectedEmail?.agent_trace?.preview ?? null;
  }

  save(): void {
    if (!this.canSave || !this.selectedProduct?.id) return;

    this.saving = true;
    this.errorMessage = '';
    this.result = null;

    this.saleService.create(this.selectedProduct.id, this.quantity).subscribe({
      next: (sale) => {
        this.saving = false;
        this.result = sale;
        this.messages.add({
          severity: 'success',
          summary: 'Venta registrada',
          detail: `Venta #${sale.id} por ${this.money(sale.total)}`,
          life: 4000,
        });
        this.loadProducts();
        this.loadPendingEmails();
      },
      error: (error) => {
        this.saving = false;
        this.errorMessage =
          error?.error?.error ??
          error?.error?.details?.quantity ??
          'No se pudo registrar la venta.';
        this.messages.add({
          severity: 'error',
          summary: 'Venta rechazada',
          detail: this.errorMessage,
          life: 4500,
        });
        this.checkMcpStock();
      },
    });
  }

  checkMcpStock(): void {
    if (!this.selectedProduct?.id) return;
    this.mcpLoading = true;
    this.mcpError = '';
    this.mcp.callTool('verificar_disponibilidad', {
      productId: this.selectedProduct.id,
      cantidad: this.quantity,
    }).subscribe({
      next: (response) => {
        this.mcpLoading = false;
        if (response?.error) {
          this.mcpError = response.error.message;
          this.mcpStock = null;
          return;
        }
        const text = response?.result?.content?.[0]?.text;
        try {
          this.mcpStock = text ? JSON.parse(text) : null;
        } catch {
          this.mcpStock = null;
          this.mcpError = 'MCP devolvió una respuesta no válida.';
        }
      },
      error: (error) => {
        this.mcpLoading = false;
        this.mcpStock = null;
        this.mcpError = error?.error?.error ?? 'MCP no respondió.';
      },
    });
  }

  askAssistant(): void {
    if (!this.selectedProduct?.id || !this.assistantQuestion.trim() || this.assistantLoading) return;
    this.assistantLoading = true;
    this.assistantAnswer = null;
    this.assistant.ask(this.selectedProduct.id, this.assistantQuestion.trim(), this.quantity).subscribe({
      next: (answer) => {
        this.assistantLoading = false;
        this.assistantAnswer = answer;
      },
      error: (error) => {
        this.assistantLoading = false;
        this.messages.add({
          severity: 'error',
          summary: 'Asistente',
          detail: error?.error?.error ?? 'No se pudo consultar el asistente.',
          life: 4000,
        });
      },
    });
  }

  useEmail(email: EmailMessage): void {
    this.selectedEmail = email;
    this.mode = 'email';
    const preview = email.agent_trace?.preview;
    if (preview?.productId) {
      const product = this.products.find((p) => p.id === Number(preview.productId));
      if (product) {
        this.selectedProduct = product;
        this.quantity = Number(preview.quantity ?? 1);
        this.clampQuantity();
        this.checkMcpStock();
      }
    }
  }

  approveEmail(): void {
    if (!this.selectedEmail || this.approvingEmail) return;
    const total = this.emailPreview?.total;
    const detail = total
      ? `Se creará la venta por $${Number(total).toFixed(2)} y se descontará stock. ¿Aprobar?`
      : 'Se creará la venta y se descontará stock. ¿Aprobar?';
    if (!window.confirm(detail)) return;

    this.approvingEmail = true;
    this.emailApprovedMessage = '';
    this.errorMessage = '';
    this.emailService.approve(this.selectedEmail.id).subscribe({
      next: (updated) => {
        this.approvingEmail = false;
        this.emailApprovedMessage = `Venta #${updated.sale_id} generada desde el correo #${updated.id}.`;
        this.selectedEmail = updated;
        this.messages.add({
          severity: 'success',
          summary: 'Correo convertido en venta',
          detail: this.emailApprovedMessage,
          life: 4500,
        });
        this.loadProducts();
        this.loadPendingEmails();
      },
      error: (error) => {
        this.approvingEmail = false;
        this.errorMessage = error?.error?.error ?? 'No se pudo aprobar el pedido.';
        this.messages.add({
          severity: 'error',
          summary: 'Aprobación',
          detail: this.errorMessage,
          life: 4500,
        });
        this.loadPendingEmails();
        this.checkMcpStock();
      },
    });
  }

  async runTwoSales(): Promise<void> {
    if (!this.selectedProduct?.id || this.testingSales) return;
    const productId = this.selectedProduct.id;
    const qty = this.quantity;
    this.testingSales = true;
    this.testResults = [];

    const attempts = [1, 2].map(async (n): Promise<SaleTestResult> => {
      try {
        const sale = await firstValueFrom(this.saleService.create(productId, qty));
        return { ok: true, status: 201, message: `Venta #${sale.id} registrada`, sale };
      } catch (error: any) {
        return {
          ok: false,
          status: error?.status ?? 'ERR',
          message: error?.error?.error ?? 'Error de red',
        };
      }
    });

    this.testResults = await Promise.all(attempts);
    this.testingSales = false;
    this.loadProducts();
    this.messages.add({
      severity: this.testResults.every((r) => r.ok) ? 'success' : 'warn',
      summary: 'Prueba de concurrencia',
      detail: this.testResults
        .map((r) => `${r.status}: ${r.message}`)
        .join(' · '),
      life: 6000,
    });
  }

  reset(): void {
    this.result = null;
    this.errorMessage = '';
    this.quantity = 1;
    this.assistantAnswer = null;
    this.testResults = [];
    this.loadProducts();
  }

  goProducts(): void {
    this.router.navigate(['/products']);
  }

  goEmails(): void {
    this.router.navigate(['/emails']);
  }

  goMcp(): void {
    this.router.navigate(['/mcp']);
  }

  money(value: number | undefined): string {
    return new Intl.NumberFormat('es-EC', {
      style: 'currency',
      currency: 'USD',
      minimumFractionDigits: 2,
    }).format(Number(value ?? 0));
  }

  stockSeverity(stock: number | undefined): 'success' | 'warn' | 'danger' {
    if ((stock ?? 0) > 10) return 'success';
    if ((stock ?? 0) > 0) return 'warn';
    return 'danger';
  }

  mcpSeverity(): 'success' | 'warn' | 'danger' {
    if (!this.mcpStock) return 'warn';
    return this.mcpStock.suficiente ? 'success' : 'danger';
  }

  emailProduct(email: EmailMessage): string {
    return email.agent_trace?.preview?.productName ?? 'Producto sin resolver';
  }

  emailQuantity(email: EmailMessage): number {
    return Number(email.agent_trace?.preview?.quantity ?? 0);
  }

  emailTotal(email: EmailMessage): number {
    return Number(email.agent_trace?.preview?.total ?? 0);
  }
}
