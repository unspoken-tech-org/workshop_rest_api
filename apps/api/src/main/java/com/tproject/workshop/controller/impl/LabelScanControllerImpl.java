package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.LabelScanController;
import com.tproject.workshop.dto.labelscan.LabelScanResponse;
import com.tproject.workshop.dto.labelscan.LabelScanSampleResponse;
import com.tproject.workshop.labelscan.LabelScanService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
public class LabelScanControllerImpl implements LabelScanController {

    private final LabelScanService labelScanService;

    @Override
    public LabelScanResponse create(String customerId, MultipartFile image) {
        return labelScanService.create(customerId, image);
    }

    @Override
    public LabelScanSampleResponse saveSample(String scanId, MultipartFile image) {
        return labelScanService.saveSample(scanId, image);
    }
}
