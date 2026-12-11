import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

export interface McpTool {
  name: string;
  description: string;
  inputSchema: any;
}

@Injectable({ providedIn: 'root' })
export class McpService {
  private readonly url = 'http://localhost:8080/mcp';
  private seq = 0;

  constructor(private http: HttpClient) {}

  initialize(): Observable<any> {
    return this.rpc('initialize', {
      protocolVersion: '2024-11-05',
      capabilities: {},
      clientInfo: { name: 'qph-angular', version: '1.0.0' },
    });
  }

  listTools(): Observable<any> {
    return this.rpc('tools/list', {});
  }

  callTool(name: string, args: Record<string, unknown>): Observable<any> {
    return this.rpc('tools/call', { name, arguments: args });
  }

  private rpc(method: string, params: Record<string, unknown>): Observable<any> {
    return this.http.post<any>(this.url, {
      jsonrpc: '2.0',
      id: ++this.seq,
      method,
      params,
    });
  }
}
