package com.capstone.benefit.model;

import java.util.List;

public record Exclusion(String productId, String name, String typeLabel, List<String> reasons) {
}
