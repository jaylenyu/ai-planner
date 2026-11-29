package us.dateplanner.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import us.dateplanner.category.dto.CreateCategoryRequest;
import us.dateplanner.category.dto.UpdateCategoryRequest;
import us.dateplanner.common.ApiException;
import us.dateplanner.entity.Category;
import us.dateplanner.repository.CategoryRepository;

/** Port of category.service.spec.ts (3 cases) plus trim/default-color behaviour. */
@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock CategoryRepository categories;
    @InjectMocks CategoryService service;

    private static void assertStatus(Throwable t, HttpStatus status) {
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(status);
    }

    @Test
    void create는_중복_이름이면_409를_던진다() {
        when(categories.saveAndFlush(any(Category.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThatThrownBy(() -> service.create("user-1", new CreateCategoryRequest("데이트", "#111111")))
                .satisfies(t -> assertStatus(t, HttpStatus.CONFLICT))
                .hasMessage("이미 존재하는 카테고리 이름입니다.");
    }

    @Test
    void update는_소유하지_않은_카테고리면_404를_던진다() {
        when(categories.findByIdAndUserId("cat-1", "user-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update("user-1", "cat-1", new UpdateCategoryRequest("새 카테고리", null)))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND))
                .hasMessage("카테고리를 찾을 수 없습니다.");
    }

    @Test
    void delete는_소유하지_않은_카테고리면_404를_던진다() {
        when(categories.findByIdAndUserId("cat-1", "user-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete("user-1", "cat-1"))
                .satisfies(t -> assertStatus(t, HttpStatus.NOT_FOUND));
    }

    @Test
    void create는_이름을_trim하고_색이_비면_기본색을_쓴다() {
        when(categories.saveAndFlush(any(Category.class))).thenAnswer(inv -> inv.getArgument(0));

        var created = service.create("user-1", new CreateCategoryRequest("  데이트 ", "   "));

        assertThat(created.name()).isEqualTo("데이트");
        assertThat(created.color()).isEqualTo("#6366f1");
        assertThat(created.userId()).isEqualTo("user-1");
    }

    @Test
    void delete는_소유한_카테고리를_지우고_deleted를_돌려준다() {
        Category c = new Category();
        when(categories.findByIdAndUserId("cat-1", "user-1")).thenReturn(Optional.of(c));

        assertThat(service.delete("user-1", "cat-1")).containsEntry("deleted", true);
        verify(categories).delete(c);
    }
}
