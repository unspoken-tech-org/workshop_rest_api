package com.tproject.workshop.dto.serviceorder;

import java.util.List;

/** Autocomplete matches plus quick suggestions (most used for the type, decision 12). */
public record AccessoriesResponse(List<Item> results, List<Item> suggestions) {

    public record Item(int id, String name) {}
}
