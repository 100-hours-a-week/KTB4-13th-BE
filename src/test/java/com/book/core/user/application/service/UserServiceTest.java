package com.book.core.user.application.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

import com.book.core.library.application.usecase.DeleteAllLibraryBooksUseCase;
import com.book.core.onboarding.application.usecase.DeleteUserOnboardingDataUseCase;
import com.book.core.onboarding.application.usecase.RequestProfileSyncUseCase;
import com.book.core.product.application.usecase.DeleteProductViewsUseCase;
import com.book.core.user.application.usecase.CompleteUserDeletionUseCase;
import com.book.core.user.application.usecase.FindWithdrawalTargetsUseCase;
import com.book.core.user.application.usecase.FindWithdrawalUnlinkProvidersUseCase;
import com.book.core.user.application.usecase.GetMyInfoUseCase;
import com.book.core.user.application.usecase.RequestUserDeletionUseCase;
import com.book.core.user.application.usecase.UnlinkWithdrawalProvidersUseCase;
import com.book.core.user.application.usecase.UpdateMyInfoUseCase;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {
    @Mock
    private GetMyInfoUseCase getMyInfoUseCase;
    @Mock
    private UpdateMyInfoUseCase updateMyInfoUseCase;
    @Mock
    private RequestUserDeletionUseCase requestUserDeletionUseCase;
    @Mock
    private FindWithdrawalTargetsUseCase findWithdrawalTargetsUseCase;
    @Mock
    private FindWithdrawalUnlinkProvidersUseCase findWithdrawalUnlinkProvidersUseCase;
    @Mock
    private UnlinkWithdrawalProvidersUseCase unlinkWithdrawalProvidersUseCase;
    @Mock
    private DeleteUserOnboardingDataUseCase deleteUserOnboardingDataUseCase;
    @Mock
    private DeleteAllLibraryBooksUseCase deleteAllLibraryBooksUseCase;
    @Mock
    private DeleteProductViewsUseCase deleteProductViewsUseCase;
    @Mock
    private CompleteUserDeletionUseCase completeUserDeletionUseCase;
    @Mock
    private RequestProfileSyncUseCase requestProfileSyncUseCase;
    @InjectMocks
    private UserService userService;

    @Test
    void 탈퇴를_완료하기_전에_상품_조회_기록을_지운다() {
        when(findWithdrawalTargetsUseCase.execute()).thenReturn(List.of(42L));
        when(findWithdrawalUnlinkProvidersUseCase.execute(42L)).thenReturn(Optional.of(List.of()));

        userService.completeUserDeletion();

        final InOrder order = inOrder(deleteProductViewsUseCase, completeUserDeletionUseCase);
        order.verify(deleteProductViewsUseCase).execute(42L);
        order.verify(completeUserDeletionUseCase).execute(42L);
    }
}
