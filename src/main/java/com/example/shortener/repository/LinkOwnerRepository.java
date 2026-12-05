package com.example.shortener.repository;

import com.example.shortener.domain.LinkOwner;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LinkOwnerRepository extends JpaRepository<LinkOwner, String> {
}
