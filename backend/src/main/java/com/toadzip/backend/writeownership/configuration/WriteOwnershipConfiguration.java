package com.toadzip.backend.writeownership.configuration;

import com.toadzip.backend.writeownership.controller.WriteLocked;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import java.lang.reflect.Method;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.interceptor.TransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttributeSource;

@Configuration(proxyBeanMethods = false)
// 소유권 검증이 실제 트랜잭션 안에서 행 잠금을 유지하도록 transaction advice를 먼저 실행한다.
@EnableTransactionManagement(order = Ordered.LOWEST_PRECEDENCE - 1)
public class WriteOwnershipConfiguration {

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public static Advisor writeOwnershipAdvisor(
            TransactionAttributeSource transactionAttributes,
            ObjectProvider<WriteOwnershipGuard> guard
    ) {
        StaticMethodMatcherPointcut pointcut = new StaticMethodMatcherPointcut() {
            @Override
            public boolean matches(Method method, Class<?> targetClass) {
                // Spring Data의 내부 transaction advice는 별도 순서다. 쓰기는 Service/Store에서 검증한다.
                if (Repository.class.isAssignableFrom(targetClass)) {
                    return false;
                }
                TransactionAttribute attribute = transactionAttributes.getTransactionAttribute(method, targetClass);
                return attribute != null && !attribute.isReadOnly();
            }
        };
        MethodInterceptor interceptor = invocation -> {
            guard.getObject().verifyWrite();
            return invocation.proceed();
        };
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(pointcut, interceptor);
        advisor.setOrder(Ordered.LOWEST_PRECEDENCE);
        return advisor;
    }

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public static Advisor writeLockedAdvisor(ObjectProvider<WriteOwnershipService> ownership) {
        MethodInterceptor interceptor = invocation -> {
            try (var lease = ownership.getObject().acquire()) {
                return invocation.proceed();
            }
        };
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(
                AnnotationMatchingPointcut.forMethodAnnotation(WriteLocked.class), interceptor);
        // 소유권을 잡은 뒤에 트랜잭션을 열도록 transaction advice 바로 바깥에서 실행한다.
        // 메서드 보안·검증 advice보다는 안쪽이라 권한·검증에 실패한 요청은 잠금을 잡지 않는다.
        advisor.setOrder(Ordered.LOWEST_PRECEDENCE - 2);
        return advisor;
    }
}
