package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.model.ParameterizeApplyRequest;
import com.smarttesting.platform.model.ParameterizeProposeRequest;
import com.smarttesting.platform.model.ParameterizeSelection;
import com.smarttesting.platform.service.EnvironmentService;
import com.smarttesting.platform.service.NlpParameterizationService;
import com.smarttesting.platform.service.ProjectService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.validation.ConstraintViolation;
import javax.validation.Validation;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 参数化两个接口的薄层单测（Service 全部 Mock，不连库、不调 AI）。
 */
@ExtendWith(MockitoExtension.class)
class ParameterizationControllerTest {

    @Nested
    @DisplayName("POST /parameterize/propose")
    class Propose {

        @Mock private NlpParameterizationService service;
        @Mock private ProjectService projectService;
        @InjectMocks private ParameterizationController controller;

        @Test
        @DisplayName("200：按项目 + 环境提案，nlp 先 trim")
        void ok() {
            when(projectService.getById("p1")).thenReturn(new Project());
            NlpParameterizationService.Proposal p = new NlpParameterizationService.Proposal();
            p.getItems().add(new NlpParameterizationService.Item());
            when(service.proposeFor("p1", "e1", "输入 张三", null)).thenReturn(p);
            ResponseEntity<?> resp = controller.propose(new ParameterizeProposeRequest("p1", "e1", "  输入 张三 "));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody()).isSameAs(p);
        }

        @Test
        @DisplayName("404：项目不存在，不调用提案")
        void projectNotFound() {
            when(projectService.getById("p9")).thenReturn(null);
            ResponseEntity<?> resp = controller.propose(new ParameterizeProposeRequest("p9", "e1", "x"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            verify(service, never()).proposeFor(any(), any(), any(), any());
        }

        @Test
        @DisplayName("400：环境不属于该项目")
        void envNotInProject() {
            when(projectService.getById("p1")).thenReturn(new Project());
            when(service.proposeFor("p1", "x", "x", null)).thenThrow(new IllegalArgumentException("环境不存在或不属于该项目: x"));
            ResponseEntity<?> resp = controller.propose(new ParameterizeProposeRequest("p1", "x", "x"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    @Nested
    @DisplayName("POST /parameterize/stream")
    class Stream {

        @Mock private NlpParameterizationService service;
        @Mock private ProjectService projectService;
        @Mock private EnvironmentService environmentService;
        @InjectMocks private ParameterizationController controller;

        @Test
        @DisplayName("404：项目不存在（不建立 SSE）")
        void projectNotFound() {
            when(projectService.getById("p9")).thenReturn(null);
            ResponseEntity<SseEmitter> resp = controller.stream(new ParameterizeProposeRequest("p9", "e1", "x"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        @DisplayName("200：text/event-stream；环境不属于项目时在流内报 error 且不计算候选")
        void sseAndEnvError() throws Exception {
            when(projectService.getById("p1")).thenReturn(new Project());
            when(environmentService.resolveEffective("p1", "x")).thenThrow(new IllegalArgumentException("环境不存在或不属于该项目: x"));
            ResponseEntity<SseEmitter> resp = controller.stream(new ParameterizeProposeRequest("p1", "x", "x"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_EVENT_STREAM);
            verify(service, after(1500).never()).proposeStreaming(anyString(), any(Environment.class), any(), any());
        }
    }

    @Nested
    @DisplayName("POST /parameterize/apply")
    class Apply {

        @Mock private NlpParameterizationService service;
        @Mock private ProjectService projectService;
        @InjectMocks private ParameterizationController controller;

        @Test
        @DisplayName("200：原样透传给纯函数")
        void passthrough() {
            List<ParameterizeSelection> sel = List.of(new ParameterizeSelection("custName", "张三", "exact", List.of(0)));
            NlpParameterizationService.ApplyResult r = new NlpParameterizationService.ApplyResult();
            r.setNlp("输入 ${custName}");
            when(service.apply(eq("输入 张三"), isNull(), eq(sel))).thenReturn(r);
            ResponseEntity<?> resp = controller.apply(new ParameterizeApplyRequest("输入 张三", null, sel));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody()).isSameAs(r);
        }

        @Test
        @DisplayName("200：变量路径（中文 key + 数组下标）不被拦截")
        void nestedPathVariable() {
            List<ParameterizeSelection> sel = List.of(new ParameterizeSelection("贷款[0].参贷人[1].手机号码", "00000000003", "exact", List.of(0)));
            NlpParameterizationService.ApplyResult r = new NlpParameterizationService.ApplyResult();
            r.setNlp("手机号输入${贷款[0].参贷人[1].手机号码}");
            when(service.apply(eq("手机号输入00000000003"), isNull(), eq(sel))).thenReturn(r);
            ResponseEntity<?> resp = controller.apply(new ParameterizeApplyRequest("手机号输入00000000003", null, sel));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody()).isSameAs(r);
        }

        @Test
        @DisplayName("Bean Validation：变量路径（中文 key + 数组下标）不产生约束违反")
        void nestedPathVariablePassesBeanValidation() {
            ParameterizeSelection sel = new ParameterizeSelection("贷款[0].参贷人[1].手机号码", "00000000003", "exact", List.of(0));
            Set<ConstraintViolation<ParameterizeSelection>> violations =
                    Validation.buildDefaultValidatorFactory().getValidator().validate(sel);
            assertThat(violations).isEmpty();
        }

        @Test
        @DisplayName("400：变量路径语法非法时不调用纯函数")
        void invalidPathVariable() {
            List<ParameterizeSelection> sel = List.of(new ParameterizeSelection("a[0]b", "x", "exact", List.of(0)));
            ResponseEntity<?> resp = controller.apply(new ParameterizeApplyRequest("输入 x", null, sel));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            verify(service, never()).apply(any(), any(), any());
        }
    }
}
