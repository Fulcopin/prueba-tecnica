import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

export interface OrderEvent {
  id: number;
  eventType: string;
  fromStage: number | null;
  toStage: number | null;
  actor: string;
  detail: string;
  createdAt: string;
}

export interface Order {
  id: number;
  emailId: number | null;
  customerEmail: string;
  productId: number;
  productName: string;
  quantity: number;
  unitPrice: number;
  subtotal: number;
  iva: number;
  total: number;
  stage: number;
  stageLabel: string;
  status: string;
  guardianStatus: string;
  saleId: number | null;
  createdAt: string;
  approvedAt: string | null;
  approvedBy: string | null;
  events: OrderEvent[];
}

@Injectable({ providedIn: 'root' })
export class OrderService {
  private readonly apiUrl = 'http://localhost:8080/api/orders';

  constructor(private http: HttpClient) {}

  list(status?: string): Observable<Order[]> {
    const query = status ? `?status=${encodeURIComponent(status)}` : '';
    return this.http.get<Order[]>(`${this.apiUrl}${query}`);
  }

  get(id: number): Observable<Order> {
    return this.http.get<Order>(`${this.apiUrl}/${id}`);
  }

  approve(id: number): Observable<Order> {
    return this.http.post<Order>(`${this.apiUrl}/${id}/approve`, {});
  }

  reject(id: number): Observable<Order> {
    return this.http.post<Order>(`${this.apiUrl}/${id}/reject`, {});
  }
}
