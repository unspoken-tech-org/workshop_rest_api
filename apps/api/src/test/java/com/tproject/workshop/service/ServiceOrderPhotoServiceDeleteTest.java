package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tproject.workshop.enums.PhotoCategory;
import com.tproject.workshop.enums.PhotoStatus;
import com.tproject.workshop.exception.PhotoStorageUnavailableException;
import com.tproject.workshop.model.ServiceOrderPhoto;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.repository.ServiceOrderPhotoRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import com.tproject.workshop.repository.TechnicianRepository;
import com.tproject.workshop.storage.PhotoStorage;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ServiceOrderPhotoServiceDeleteTest {

    private final ServiceOrderRepository orders = mock(ServiceOrderRepository.class);
    private final ServiceOrderPhotoRepository photos = mock(ServiceOrderPhotoRepository.class);
    private final TechnicianRepository technicians = mock(TechnicianRepository.class);
    private final PhotoStorage storage = mock(PhotoStorage.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final ServiceOrderPhotoService service =
            new ServiceOrderPhotoService(
                    orders,
                    photos,
                    technicians,
                    mock(ServiceOrderPhotoItemMapper.class),
                    storage,
                    Clock.systemUTC(),
                    entityManager);

    @Test
    void shouldKeepRowAndWriteNoHistory_whenSecondObjectFails() {
        ServiceOrderPhoto photo = new ServiceOrderPhoto();
        photo.setStatus(PhotoStatus.CONFIRMED);
        photo.setCategory(PhotoCategory.DEFEITO);
        photo.setPhotoUuid(UUID.randomUUID());
        photo.setStorageKey("os/1/a.webp");
        photo.setThumbnailKey("os/1/a_thumb.webp");
        when(orders.lockStatusById(1)).thenReturn(Optional.of("NOVO"));
        when(photos.findByIdAndServiceOrderId(5L, 1)).thenReturn(Optional.of(photo));
        when(technicians.findById(3)).thenReturn(Optional.of(new Technician()));
        doThrow(PhotoStorageUnavailableException.failed("delete", new IllegalStateException()))
                .when(storage)
                .delete("os/1/a_thumb.webp");

        assertThatThrownBy(() -> service.delete(1, 5L, 3))
                .isInstanceOf(PhotoStorageUnavailableException.class);

        verify(storage).delete("os/1/a.webp");
        verify(photos, never()).delete(any());
        verify(entityManager, never()).persist(any());
    }
}
