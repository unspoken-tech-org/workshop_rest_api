package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.ServiceOrderPhotoController;
import com.tproject.workshop.dto.photo.PhotoUploadIntentRequest;
import com.tproject.workshop.dto.photo.PhotoUploadIntentResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoListResponse;
import com.tproject.workshop.dto.photo.ServiceOrderPhotoResponse;
import com.tproject.workshop.service.ServiceOrderPhotoQueryService;
import com.tproject.workshop.service.ServiceOrderPhotoService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ServiceOrderPhotoControllerImpl implements ServiceOrderPhotoController {

    private final ServiceOrderPhotoService service;
    private final ServiceOrderPhotoQueryService queryService;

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

    @Override
    public ResponseEntity<ServiceOrderPhotoListResponse> list(int id, String ifNoneMatch) {
        ServiceOrderPhotoQueryService.PhotoListing listing = queryService.list(id, ifNoneMatch);
        if (listing.notModified()) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(listing.etag()).build();
        }
        return ResponseEntity.ok().eTag(listing.etag()).body(listing.body());
    }
}
