package com.book;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static org.assertj.core.api.Assertions.assertThat;

import com.book.core.address.domain.Address;
import com.book.core.auth.application.service.SignUpService;
import com.book.core.book.domain.Book;
import com.book.core.cancel.domain.Cancel;
import com.book.core.cancel.domain.CancelBalance;
import com.book.core.cart.application.usecase.AddCartItemUseCase;
import com.book.core.cart.application.usecase.ModifyCartItemUseCase;
import com.book.core.cart.domain.Cart;
import com.book.core.cart.domain.CartItem;
import com.book.core.category.domain.Category;
import com.book.core.coupon.domain.Coupon;
import com.book.core.coupon.domain.CouponTarget;
import com.book.core.coupon.domain.OwnedCoupon;
import com.book.core.memory.domain.UserMemory;
import com.book.core.merchant.domain.Merchant;
import com.book.core.merchant.domain.MerchantProductMapping;
import com.book.core.order.application.service.OrderService;
import com.book.core.order.domain.Order;
import com.book.core.order.domain.OrderAddress;
import com.book.core.order.domain.OrderItem;
import com.book.core.payment.domain.Payment;
import com.book.core.payment.domain.PaymentHistory;
import com.book.core.point.domain.PointBalance;
import com.book.core.point.domain.PointHistory;
import com.book.core.product.domain.Product;
import com.book.core.product.domain.ProductCategory;
import com.book.core.review.application.service.ReviewService;
import com.book.core.review.domain.Review;
import com.book.core.review.domain.ReviewHistory;
import com.book.core.settlement.domain.Settlement;
import com.book.core.settlement.domain.SettlementTarget;
import com.book.core.user.domain.User;
import com.book.core.user.domain.UserProvider;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import org.springframework.transaction.annotation.Transactional;
import org.junit.jupiter.api.Test;

class ArchitectureTest {
    private static final JavaClasses CLASSES =
        new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.book");

    @Test
    void 도메인_모델은_상위_계층과_웹_기술에_의존하지_않는다() {
        noClasses().that().resideInAPackage("com.book.core..domain..").should().dependOnClassesThat()
            .resideInAnyPackage("..application..", "..api..", "..infrastructure..", "com.book.common.config..", "com.book.common.logging..",
                "com.book.common.response..", "org.springframework..", "com.fasterxml.jackson..")
            .check(CLASSES);
    }

    @Test
    void 애플리케이션은_API와_인프라_구현에_의존하지_않는다() {
        noClasses().that().resideInAPackage("..application..").should().dependOnClassesThat()
            .resideInAnyPackage("..api..", "..infrastructure..", "com.book.common.config..", "com.book.common.logging..",
                "com.book.common.response..", "jakarta.persistence..", "org.springframework.data..", "org.springframework.web..")
            .check(CLASSES);
    }

    @Test
    void API_계층은_인프라를_직접_호출하지_않는다() {
        noClasses().that().resideInAPackage("..api..").should().dependOnClassesThat().resideInAnyPackage("..infrastructure..")
            .check(CLASSES);
    }

    @Test
    void 인증과_회원_UseCase는_다른_UseCase를_호출하지_않는다() {
        noClasses().that().resideInAnyPackage("com.book.core.auth.application.usecase..", "com.book.core.user.application.usecase..")
            .should().dependOnClassesThat().resideInAPackage("com.book.core..application.usecase..").check(CLASSES);
    }

    @Test
    void 장바구니_담기와_수량_변경은_상품_UseCase를_직접_호출하지_않는다() {
        noClasses().that().haveFullyQualifiedName(AddCartItemUseCase.class.getName()).or()
            .haveFullyQualifiedName(ModifyCartItemUseCase.class.getName()).should().dependOnClassesThat()
            .resideInAPackage("com.book.core.product.application.usecase..").check(CLASSES);
    }

    @Test
    void 장바구니와_추천은_에이전트_대화에_의존하지_않는다() {
        noClasses().that().resideInAnyPackage("com.book.core.cart..", "com.book.core.recommendation..").should().dependOnClassesThat()
            .resideInAPackage("com.book.core.agentchat..").check(CLASSES);
    }

    @Test
    void 에이전트는_다른_기능의_저장_Port를_직접_호출하지_않는다() {
        noClasses().that().resideInAPackage("com.book.core.agentchat..").should().dependOnClassesThat()
            .resideInAnyPackage("com.book.core.cart.application.port..", "com.book.core.product.application.port..",
                "com.book.core.book.application.port..", "com.book.core.recommendation.application.port..")
            .check(CLASSES);
    }

    @Test
    void 에이전트_저장_모델은_다른_기능의_업무_모델을_저장_형식으로_사용하지_않는다() {
        noClasses().that().resideInAPackage("com.book.core.agentchat.domain..").should().dependOnClassesThat()
            .resideInAnyPackage("com.book.core.cart..", "com.book.core.recommendation..").check(CLASSES);
    }

    @Test
    void Service는_회원가입과_리뷰_쓰기와_주문_재고_조율을_제외하고_트랜잭션을_소유하지_않는다() {
        noClasses().that().resideInAPackage("com.book.core..application.service..").should().beAnnotatedWith(Transactional.class)
            .check(CLASSES);
        noMethods().that().areDeclaredInClassesThat().resideInAPackage("com.book.core..application.service..").and()
            .areDeclaredInClassesThat().doNotHaveFullyQualifiedName(SignUpService.class.getName()).and().areDeclaredInClassesThat()
            .doNotHaveFullyQualifiedName(ReviewService.class.getName()).and().areDeclaredInClassesThat()
            .doNotHaveFullyQualifiedName(OrderService.class.getName()).should().beAnnotatedWith(Transactional.class).check(CLASSES);
    }

    @Test
    void 공통_코드는_기능에_의존하지_않는다() {
        noClasses().that().resideInAPackage("com.book.common..").should().dependOnClassesThat().resideInAPackage("com.book.core..")
            .check(CLASSES);
    }

    @Test
    void 업무_모델은_JPA_Entity를_겸한다() {
        assertThat(Settlement.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(SettlementTarget.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Merchant.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(MerchantProductMapping.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Payment.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(PaymentHistory.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Cancel.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(CancelBalance.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Address.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Cart.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(CartItem.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(PointBalance.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(PointHistory.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Category.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Coupon.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(CouponTarget.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(OwnedCoupon.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Book.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Product.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(ProductCategory.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Order.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(OrderItem.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(OrderAddress.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(Review.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(ReviewHistory.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(User.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(UserProvider.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(UserMemory.class.isAnnotationPresent(Entity.class)).isTrue();
    }
}
