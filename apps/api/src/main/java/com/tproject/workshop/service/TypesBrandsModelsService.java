package com.tproject.workshop.service;

import com.tproject.workshop.dto.serviceorder.TypeBrandModelInputDtoRecord;
import com.tproject.workshop.dto.typesBrandsModels.TypeRecord;
import com.tproject.workshop.exception.ValidationException;
import com.tproject.workshop.exception.WorkshopException;
import com.tproject.workshop.model.Brand;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.Model;
import com.tproject.workshop.model.Type;
import com.tproject.workshop.repository.BrandRepository;
import com.tproject.workshop.repository.ModelRepository;
import com.tproject.workshop.repository.TypeRepository;
import com.tproject.workshop.repository.TypesBrandsModelsRepository;
import com.tproject.workshop.utils.CatalogName;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TypesBrandsModelsService {

    private final TypesBrandsModelsRepository typesBrandsModelsRepository;
    private final TypeService typeService;
    private final BrandService brandService;
    private final ModelService modelService;
    private final TypeRepository typeRepository;
    private final BrandRepository brandRepository;
    private final ModelRepository modelRepository;

    @Transactional
    public BrandsModelsTypes createOrReturnExistentBrandModelType(
            TypeBrandModelInputDtoRecord typeBrandModel) {
        Type type = typeService.createOrReturnExistentType(typeBrandModel.type());
        Brand brand = brandService.createOrReturnExistentBrand(typeBrandModel.brand());
        Model model = modelService.createOrReturnExistentModel(typeBrandModel.model());
        return findOrCreateCombination(type, brand, model);
    }

    /**
     * Option B resolution for save endpoints: type, brand and model must already exist (matched by
     * {@code name_key}); only the combination is find-or-created. Missing items fail with {@code
     * VALIDATION_ERROR} and never create catalog entries.
     */
    @Transactional
    public BrandsModelsTypes findExistentBrandModelTypeOrFail(
            TypeBrandModelInputDtoRecord typeBrandModel) {
        List<String> missing = new ArrayList<>();

        Type type =
                typeRepository
                        .findByNameKey(CatalogName.nameKey(typeBrandModel.type()))
                        .orElse(null);
        if (type == null) {
            missing.add(
                    "Tipo '"
                            + typeBrandModel.type()
                            + "' não existe no catálogo; selecione ou crie pelo campo");
        }
        Brand brand =
                brandRepository
                        .findByNameKey(CatalogName.nameKey(typeBrandModel.brand()))
                        .orElse(null);
        if (brand == null) {
            missing.add(
                    "Marca '"
                            + typeBrandModel.brand()
                            + "' não existe no catálogo; selecione ou crie pelo campo");
        }
        Model model =
                modelRepository
                        .findByNameKey(CatalogName.nameKey(typeBrandModel.model()))
                        .orElse(null);
        if (model == null) {
            missing.add(
                    "Modelo '"
                            + typeBrandModel.model()
                            + "' não existe no catálogo; selecione ou crie pelo campo");
        }
        if (!missing.isEmpty()) {
            throw new ValidationException(String.join("; ", missing));
        }

        return findOrCreateCombination(type, brand, model);
    }

    private BrandsModelsTypes findOrCreateCombination(Type type, Brand brand, Model model) {
        return typesBrandsModelsRepository
                .findByIdBrandAndIdModelAndIdType(
                        type.getIdType(), brand.getIdBrand(), model.getIdModel())
                .orElseGet(() -> {
                    typesBrandsModelsRepository.insertIgnore(
                            brand.getIdBrand(), model.getIdModel(), type.getIdType());
                    return typesBrandsModelsRepository
                            .findByIdBrandAndIdModelAndIdType(
                                    type.getIdType(), brand.getIdBrand(), model.getIdModel())
                            .orElseThrow(() ->
                                    new WorkshopException(
                                            "Erro ao criar ou buscar associação de tipo, marca e modelo"));
                });
    }

    public List<TypeRecord> getTypesBrandsModels() {
        return typesBrandsModelsRepository.getTypesBrandsModels();
    }
}
