import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

export interface StockAnswer {
  answer: string;
  model: string;
  usage: {
    prompt_tokens: number;
    completion_tokens: number;
    total_tokens: number;
  };
  productId: number;
  productName: string;
  stock: number;
  unitPrice: number;
}

@Injectable({ providedIn: 'root' })
export class StockAssistantService {
  // Spring arma el contexto y llama a Groq directamente.
  private readonly apiUrl = 'http://localhost:8080/api/ai/stock';

  constructor(private http: HttpClient) {}

  ask(productId: number, question: string, quantity?: number): Observable<StockAnswer> {
    return this.http.post<StockAnswer>(`${this.apiUrl}/ask`, { productId, question, quantity });
  }
}
