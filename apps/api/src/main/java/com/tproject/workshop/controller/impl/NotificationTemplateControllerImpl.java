package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.NotificationTemplateController;
import com.tproject.workshop.dto.notification.NotificationTemplateResponse;
import com.tproject.workshop.dto.notification.NotificationTemplateUpdateRequest;
import com.tproject.workshop.service.NotificationTemplateService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class NotificationTemplateControllerImpl implements NotificationTemplateController {

    private final NotificationTemplateService notificationTemplateService;

    @Override
    public List<NotificationTemplateResponse> list() {
        return notificationTemplateService.list();
    }

    @Override
    public NotificationTemplateResponse find(String key) {
        return notificationTemplateService.find(key);
    }

    @Override
    public NotificationTemplateResponse update(
            String key, @Valid NotificationTemplateUpdateRequest request) {
        return notificationTemplateService.update(key, request);
    }
}
