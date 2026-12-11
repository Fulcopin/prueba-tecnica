package com.example.demo.service;

import com.example.demo.dto.SaleRequest;
import com.example.demo.dto.SaleResponse;

public interface SaleService {

    SaleResponse create(SaleRequest request);
}
