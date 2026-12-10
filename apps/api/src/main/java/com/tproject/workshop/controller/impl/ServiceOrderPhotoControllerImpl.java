package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.ServiceOrderPhotoController;
import com.tproject.workshop.dto.photo.PhotoUploadIntentRequest;
import com.tproject.workshop.dto.photo.PhotoUploadIntentResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoResponse;
import com.tproject.workshop.service.ServiceOrderPhotoService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ServiceOrderPhotoControllerImpl implements ServiceOrderPhotoController {

    private final ServiceOrderPhotoService service;

    @Override
    public PhotoUploadIntentResponse createUploadIntent(int id, PhotoUploadIntentRequest request) {
        return service.createUploadIntent(id, request);
    }

    @Override
    public ServiceOrderPhotoResponse confirm(int id, long photoId) {
        return service.confirm(id, photoId);
    }

    @Override
    public void delete(int id, long photoId, Integer technicianId) {
        service.delete(id, photoId, technicianId);
    }
}
