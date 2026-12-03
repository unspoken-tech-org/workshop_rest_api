package com.tproject.workshop.repository;

import com.tproject.workshop.model.NotificationTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface NotificationTemplateRepository
        extends JpaRepository<NotificationTemplate, String> {}
