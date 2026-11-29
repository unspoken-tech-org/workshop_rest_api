package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.AccessoryController;
import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import com.tproject.workshop.service.ServiceOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AccessoryControllerImpl implements AccessoryController {

    private final ServiceOrderService service;

    @Override
    public AccessoriesResponse search(String q, Integer typeId) {
        return service.accessories(q, typeId);
    }
}
