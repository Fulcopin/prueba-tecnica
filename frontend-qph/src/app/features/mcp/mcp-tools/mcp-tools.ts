import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { forkJoin } from 'rxjs';

import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { InputNumberModule } from 'primeng/inputnumber';
import { SelectModule } from 'primeng/select';
import { TableModule } from 'primeng/table';
import { TagModule } from 'primeng/tag';
import { ToastModule } from 'primeng/toast';
import { MessageService } from 'primeng/api';

import { McpService } from '../../../core/services/mcp';

@Component({
  selector: 'app-mcp-tools',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    ButtonModule,
    InputTextModule,
    InputNumberModule,
    SelectModule,
    TableModule,
    TagModule,
    ToastModule,
  ],
  providers: [MessageService],
  templateUrl: './mcp-tools.html',
  styleUrls: ['./mcp-tools.scss'],
})
export class McpToolsComponent implements OnInit {
  private mcp = inject(McpService);
  private router = inject(Router);
  private messages = inject(MessageService);

  products: any[] = [];
  summary: any = null;
  search = '';
  productId: number | null = null;
  quantity = 5;
  umbral = 5;

  stockResult: any = null;
  availability: any = null;
  lowStock: any = null;
  raw = '';
  showRaw = false;

  loading = false;
  consulting = false;
  checking = false;
  loadingLow = false;
  error = '';

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading = true;
    this.error = '';
    this.mcp.initialize().subscribe({
      next: () => this.loadOverview(),
      error: (err) => {
        this.loading = false;
        this.error = err?.error?.error ?? 'No se pudo inicializar el MCP.';
      },
    });
  }

  loadOverview(): void {
    this.loading = true;
    this.error = '';
    forkJoin({
      products: this.mcp.callTool('listar_productos', {}),
      summary: this.mcp.callTool('resumen_stock', {}),
    }).subscribe({
      next: ({ products, summary }) => {
        this.loading = false;
        try {
          const inventory = this.parse(products);
          this.products = inventory.productos ?? [];
          this.summary = this.parse(summary);
          this.raw = JSON.stringify({ inventory, summary: this.summary }, null, 2);
          if (this.productId == null && this.products.length) {
            this.productId = this.products[0].id;
          }
          if (this.productId != null) {
            this.stockResult = this.products.find((p) => p.id === this.productId) ?? null;
          }
        } catch (err: any) {
          this.error = err?.message ?? 'Respuesta MCP no válida.';
        }
      },
      error: (err) => {
        this.loading = false;
        this.error = err?.error?.error ?? 'No se pudo consultar el inventario.';
      },
    });
  }

  get filteredProducts(): any[] {
    const term = this.search.trim().toLowerCase();
    if (!term) return this.products;
    return this.products.filter((p) =>
      `${p.id} ${p.nombre}`.toLowerCase().includes(term)
    );
  }

  get selectedProduct(): any {
    return this.products.find((p) => p.id === Number(this.productId)) ?? null;
  }

  consult(product?: any): void {
    if (product) {
      this.productId = product.id;
      this.stockResult = product;
    }
    if (this.productId == null || this.consulting) return;

    this.consulting = true;
    this.error = '';
    this.mcp.callTool('consultar_stock', { productId: Number(this.productId) }).subscribe({
      next: (response) => {
        this.consulting = false;
        try {
          this.stockResult = this.parse(response);
          this.raw = JSON.stringify(this.stockResult, null, 2);
        } catch (err: any) {
          this.error = err?.message ?? 'Respuesta no válida.';
        }
      },
      error: (err) => {
        this.consulting = false;
        this.error = err?.error?.error ?? 'No se pudo consultar el stock.';
      },
    });
  }

  checkAvailability(): void {
    if (this.productId == null || this.checking) return;
    this.checking = true;
    this.error = '';
    this.availability = null;
    this.mcp.callTool('verificar_disponibilidad', {
      productId: Number(this.productId),
      cantidad: Number(this.quantity),
    }).subscribe({
      next: (response) => {
        this.checking = false;
        try {
          this.availability = this.parse(response);
          this.raw = JSON.stringify(this.availability, null, 2);
        } catch (err: any) {
          this.error = err?.message ?? 'Respuesta no válida.';
        }
      },
      error: (err) => {
        this.checking = false;
        this.error = err?.error?.error ?? 'No se pudo verificar la disponibilidad.';
      },
    });
  }

  loadLowStock(): void {
    if (this.loadingLow) return;
    this.loadingLow = true;
    this.error = '';
    this.mcp.callTool('stock_bajo', { umbral: Number(this.umbral) }).subscribe({
      next: (response) => {
        this.loadingLow = false;
        try {
          this.lowStock = this.parse(response);
          this.raw = JSON.stringify(this.lowStock, null, 2);
        } catch (err: any) {
          this.error = err?.message ?? 'Respuesta no válida.';
        }
      },
      error: (err) => {
        this.loadingLow = false;
        this.error = err?.error?.error ?? 'No se pudo consultar el stock bajo.';
      },
    });
  }

  selectFromTable(product: any): void {
    this.productId = product.id;
    this.stockResult = product;
    this.availability = null;
  }

  money(value: number): string {
    return new Intl.NumberFormat('es-EC', {
      style: 'currency',
      currency: 'USD',
      minimumFractionDigits: 2,
    }).format(Number(value ?? 0));
  }

  stockSeverity(stock: number): 'success' | 'warn' | 'danger' {
    if (stock <= 0) return 'danger';
    if (stock <= 5) return 'warn';
    return 'success';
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

  private parse(response: any): any {
    if (response?.error) {
      throw new Error(response.error.message ?? 'Error MCP');
    }
    const text = response?.result?.content?.[0]?.text;
    if (!text) {
      throw new Error('MCP no devolvió contenido.');
    }
    return JSON.parse(text);
  }
}
