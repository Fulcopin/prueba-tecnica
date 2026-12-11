import { Routes } from '@angular/router';
import { authGuard } from './core/guards/auth-guard';

export const routes: Routes = [
  { path: '', redirectTo: 'products', pathMatch: 'full' },
  {
    path: 'login',
    loadComponent: () =>
      import('./features/auth/login/login').then(m => m.LoginComponent)
  },
  {
    path: 'products',
    canActivate: [authGuard],
    loadChildren: () =>
      import('./features/products/products.routes').then(m => m.PRODUCT_ROUTES)
  },
  {
    path: 'emails',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./features/emails/email-inbox/email-inbox').then(m => m.EmailInboxComponent)
  },
  {
    path: 'mcp',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./features/mcp/mcp-tools/mcp-tools').then(m => m.McpToolsComponent)
  },
  {
    path: 'orders',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./features/orders/order-list/order-list').then(m => m.OrderListComponent)
  },
  {
    path: 'sales/new',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./features/sales/sale-form/sale-form').then(m => m.SaleFormComponent)
  },
  { path: '**', redirectTo: 'products' }
];