package us.dateplanner.category;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.category.dto.CategoryResponse;
import us.dateplanner.category.dto.CreateCategoryRequest;
import us.dateplanner.category.dto.UpdateCategoryRequest;
import us.dateplanner.security.AuthenticatedUser;

@RestController
@RequestMapping("/category")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping("/list")
    public List<CategoryResponse> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return categoryService.list(user.userId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryResponse create(
            @AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody CreateCategoryRequest dto) {
        return categoryService.create(user.userId(), dto);
    }

    @PatchMapping("/{id}")
    public CategoryResponse update(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdateCategoryRequest dto) {
        return categoryService.update(user.userId(), id, dto);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id, @AuthenticationPrincipal AuthenticatedUser user) {
        return categoryService.delete(user.userId(), id);
    }
}
