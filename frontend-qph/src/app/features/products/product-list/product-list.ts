import { Component, inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { ProductService } from '../../../core/services/product';
import { AuthService } from '../../../core/services/auth';
import { Product } from '../../../shared/models/product.model';
import { StockAnswer, StockAssistantService } from '../../../core/services/stock-assistant';

// PrimeNG
import { TableModule } from 'primeng/table';
import { ButtonModule } from 'primeng/button';
import { CardModule } from 'primeng/card';
import { TagModule } from 'primeng/tag';
import { ConfirmDialogModule } from 'primeng/confirmdialog';
import { ToastModule } from 'primeng/toast';
import { ToolbarModule } from 'primeng/toolbar';
import { DialogModule } from 'primeng/dialog';
import { SelectModule } from 'primeng/select';
import { TextareaModule } from 'primeng/textarea';
import { ConfirmationService, MessageService } from 'primeng/api';

@Component({
  selector: 'app-product-list',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    TableModule,
    ButtonModule,
    CardModule,
    TagModule,
    ConfirmDialogModule,
    ToastModule,
    ToolbarModule,
    DialogModule,
    SelectModule,
    TextareaModule
  ],
  providers: [ConfirmationService, MessageService],
  templateUrl: './product-list.html',
  styleUrls: ['./product-list.scss']
})
export class ProductListComponent implements OnInit {

  private productService = inject(ProductService);
  private authService = inject(AuthService);
  private router = inject(Router);
  private confirmationService = inject(ConfirmationService);
  private messageService = inject(MessageService);
  private stockAssistant = inject(StockAssistantService);

  products: Product[] = [];
  loading = false;

  assistantOpen = false;
  assistantProduct: Product | null = null;
  assistantQuestion = '¿Cuánto stock queda y cuál es el precio?';
  assistantAnswer: StockAnswer | null = null;
  assistantError = '';
  assistantLoading = false;

  ngOnInit(): void {
    this.loadProducts();
  }

  loadProducts(): void {
    this.loading = true;
    this.productService.getAll().subscribe({
      next: (data) => {
        this.products = data;
        this.loading = false;
      },
      error: () => {
        this.messageService.add({
          severity: 'error',
          summary: 'Error',
          detail: 'No se pudieron cargar los productos'
        });
        this.loading = false;
      }
    });
  }

  goToCreate(): void {
    this.router.navigate(['/products/new']);
  }

  goToEmails(): void {
    this.router.navigate(['/emails']);
  }

  goToMcp(): void {
    this.router.navigate(['/mcp']);
  }

  goToOrders(): void {
    this.router.navigate(['/orders']);
  }

  goToSale(): void {
    this.router.navigate(['/sales/new']);
  }

  openAssistant(product?: Product): void {
    this.assistantProduct = product ?? this.products.find((p) => (p.stock ?? 0) > 0) ?? null;
    this.assistantQuestion = '¿Cuánto stock queda y cuál es el precio?';
    this.assistantAnswer = null;
    this.assistantError = '';
    this.assistantOpen = true;
  }

  askAssistant(): void {
    if (!this.assistantProduct?.id || !this.assistantQuestion.trim() || this.assistantLoading) {
      return;
    }

    this.assistantLoading = true;
    this.assistantError = '';
    this.assistantAnswer = null;

    this.stockAssistant
      .ask(this.assistantProduct.id, this.assistantQuestion.trim())
      .subscribe({
        next: (answer) => {
          this.assistantLoading = false;
          this.assistantAnswer = answer;
        },
        error: (error) => {
          this.assistantLoading = false;
          this.assistantError =
            error?.error?.error ??
            'No se pudo consultar al asistente. Revisa que el gateway esté levantado.';
        }
      });
  }

  closeAssistant(): void {
    this.assistantOpen = false;
  }

  goToEdit(id: number): void {
    this.router.navigate(['/products/edit', id]);
  }

  confirmDelete(product: Product): void {
    this.confirmationService.confirm({
      message: `¿Estás seguro de eliminar "${product.nombre}"?`,
      header: 'Confirmar eliminación',
      icon: 'pi pi-exclamation-triangle',
      acceptLabel: 'Sí, eliminar',
      rejectLabel: 'Cancelar',
      acceptButtonStyleClass: 'p-button-danger',
      accept: () => this.deleteProduct(product.id!)
    });
  }

  private deleteProduct(id: number): void {
    this.productService.delete(id).subscribe({
      next: () => {
        this.messageService.add({
          severity: 'success',
          summary: 'Éxito',
          detail: 'Producto eliminado correctamente'
        });
        this.loadProducts();
      },
      error: () => {
        this.messageService.add({
          severity: 'error',
          summary: 'Error',
          detail: 'No se pudo eliminar el producto'
        });
      }
    });
  }

  getStockSeverity(stock: number): 'success' | 'warn' | 'danger' {
    if (stock > 10) return 'success';
    if (stock > 0) return 'warn';
    return 'danger';
  }

  logout(): void {
    this.authService.logout();
  }
}