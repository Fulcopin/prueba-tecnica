import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

export interface SaleResponse {
  id: number;
  productId: number;
  productName: string;
  quantity: number;
  unitPrice: number;
  subtotal: number;
  iva: number;
  total: number;
  soldAt: string;
}

@Injectable({ providedIn: 'root' })
export class SaleService {
  // El backend principal es Spring; FastAPI queda solo como gateway del LLM.
  private readonly apiUrl = 'http://localhost:8080/api/sales';

  constructor(private http: HttpClient) {}

  create(productId: number, quantity: number): Observable<SaleResponse> {
    return this.http.post<SaleResponse>(this.apiUrl, { productId, quantity });
  }
}
