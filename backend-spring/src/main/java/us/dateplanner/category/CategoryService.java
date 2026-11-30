package us.dateplanner.category;

import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import us.dateplanner.category.dto.CategoryResponse;
import us.dateplanner.category.dto.CreateCategoryRequest;
import us.dateplanner.category.dto.UpdateCategoryRequest;
import us.dateplanner.common.ApiException;
import us.dateplanner.entity.Category;
import us.dateplanner.repository.CategoryRepository;

@Service
public class CategoryService {

    private static final String DEFAULT_COLOR = "#6366f1";
    private static final String DUPLICATE = "이미 존재하는 카테고리 이름입니다.";

    private final CategoryRepository categories;

    public CategoryService(CategoryRepository categories) {
        this.categories = categories;
    }

    public List<CategoryResponse> list(String userId) {
        return categories.findByUserIdOrderByCreatedAtAsc(userId).stream().map(CategoryResponse::of).toList();
    }

    public CategoryResponse create(String userId, CreateCategoryRequest dto) {
        Category category = new Category();
        category.setUserId(userId);
        category.setName(dto.name().trim());
        String color = dto.color() == null ? "" : dto.color().trim();
        category.setColor(color.isEmpty() ? DEFAULT_COLOR : color);
        try {
            return CategoryResponse.of(categories.saveAndFlush(category));
        } catch (DataIntegrityViolationException e) {
            // Prisma P2002 (unique userId + name)
            throw ApiException.conflict(DUPLICATE);
        }
    }

    public CategoryResponse update(String userId, String categoryId, UpdateCategoryRequest dto) {
        Category existing = categories.findByIdAndUserId(categoryId, userId)
                .orElseThrow(() -> ApiException.notFound("카테고리를 찾을 수 없습니다."));
        if (dto.name() != null) existing.setName(dto.name().trim());
        if (dto.color() != null) existing.setColor(dto.color().trim());
        try {
            return CategoryResponse.of(categories.saveAndFlush(existing));
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict(DUPLICATE);
        }
    }

    public java.util.Map<String, Object> delete(String userId, String categoryId) {
        Category existing = categories.findByIdAndUserId(categoryId, userId)
                .orElseThrow(() -> ApiException.notFound("카테고리를 찾을 수 없습니다."));
        categories.delete(existing);
        return java.util.Map.of("deleted", true);
    }
}
