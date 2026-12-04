package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.CustomerContactsController;
import com.tproject.workshop.dto.contact.CustomerContactOutputDto;
import com.tproject.workshop.service.CustomerContactService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class CustomerContactsControllerImpl implements CustomerContactsController {

    private final CustomerContactService customerContactService;

    @Override
    public CustomerContactOutputDto markSentManually(int id) {
        return customerContactService.markSentManually(id);
    }
}
