package com.smarttesting.platform.controller;

import com.smarttesting.platform.entity.Environment;
import com.smarttesting.platform.entity.Project;
import com.smarttesting.platform.model.LastEnvironmentRequest;
import com.smarttesting.platform.model.ParameterResolveRequest;
import com.smarttesting.platform.service.EnvironmentService;
import com.smarttesting.platform.service.ParameterService;
import com.smarttesting.platform.service.ProjectService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 参数解析 / 环境 CRUD / 设置项目当前环境 三个接口的薄层单测（Service 全部 Mock，不连库）。
 */
@ExtendWith(MockitoExtension.class)
class EnvironmentApiTest {

    private static Environment env(String id, String projectId, String name) {
        Environment e = new Environment();
        e.setId(id);
        e.setProjectId(projectId);
        e.setName(name);
        return e;
    }

    @Nested
    @DisplayName("POST /params/resolve")
    class Resolve {

        @Mock private ParameterService parameterService;
        @Mock private ProjectService projectService;
        @InjectMocks private ParameterController controller;

        @Test
        @DisplayName("200：按项目当前环境解析")
        void ok() {
            when(projectService.getById("p1")).thenReturn(new Project());
            ParameterService.Resolution r = new ParameterService.Resolution();
            r.getValues().put("a", "1");
            when(parameterService.resolveForProject(eq("p1"), isNull(), isNull(), isNull(), any())).thenReturn(r);
            ResponseEntity<?> resp = controller.resolve(new ParameterResolveRequest("p1", null, List.of("输入 ${a}")));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(resp.getBody()).isSameAs(r);
        }

        @Test
        @DisplayName("404：项目不存在")
        void projectNotFound() {
            when(projectService.getById("p9")).thenReturn(null);
            ResponseEntity<?> resp = controller.resolve(new ParameterResolveRequest("p9", null, null));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            verify(parameterService, never()).resolveForProject(any(), any(), any(), any(), any());
        }

        @Test
        @DisplayName("400：环境不属于该项目")
        void envNotInProject() {
            when(projectService.getById("p1")).thenReturn(new Project());
            when(parameterService.resolveForProject(eq("p1"), eq("x"), isNull(), isNull(), any()))
                    .thenThrow(new IllegalArgumentException("环境不存在或不属于该项目: x"));
            ResponseEntity<?> resp = controller.resolve(new ParameterResolveRequest("p1", "x", null));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    @Nested
    @DisplayName("/environments")
    class Environments {

        @Mock private EnvironmentService environmentService;
        @Mock private ProjectService projectService;
        @InjectMocks private EnvironmentController controller;

        @Test
        @DisplayName("201：创建成功")
        void createOk() {
            Project project = new Project();
            project.setId("p1");
            when(projectService.getById("p1")).thenReturn(project);
            when(environmentService.createEnvironment(any())).thenReturn(env("e1", "p1", "UAT"));
            ResponseEntity<?> resp = controller.create(env(null, "p1", "UAT"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }

        @Test
        @DisplayName("400：重名 / 变量非法")
        void createBadRequest() {
            when(projectService.getById("p1")).thenReturn(new Project());
            when(environmentService.createEnvironment(any())).thenThrow(new IllegalArgumentException("环境名称已存在: UAT"));
            ResponseEntity<?> resp = controller.create(env(null, "p1", "UAT"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        @DisplayName("400：baseUrl 为空（创建与更新均被拒绝）")
        void emptyBaseUrl() {
            when(projectService.getById("p1")).thenReturn(new Project());
            when(environmentService.createEnvironment(any()))
                    .thenThrow(new IllegalArgumentException("baseUrl 不能为空"));
            assertThat(controller.create(env(null, "p1", "UAT")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

            when(environmentService.getById("e1")).thenReturn(env("e1", "p1", "UAT"));
            org.mockito.Mockito.doThrow(new IllegalArgumentException("baseUrl 不能为空"))
                    .when(environmentService).updateEnvironment(any());
            assertThat(controller.update("e1", env("e1", "p1", "UAT")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        @DisplayName("404：项目不存在 / 环境不存在")
        void notFound() {
            assertThat(controller.create(env(null, "p9", "UAT")).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            when(environmentService.getById("e9")).thenReturn(null);
            assertThat(controller.update("e9", env("e9", "p1", "x")).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(controller.delete("e9").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            verify(environmentService, never()).deleteEnvironment(any());
        }

        @Test
        @DisplayName("200：更新与删除")
        void updateAndDelete() {
            when(environmentService.getById("e1")).thenReturn(env("e1", "p1", "UAT"));
            assertThat(controller.update("e1", env("e1", "p1", "UAT")).getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(controller.delete("e1").getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
            verify(environmentService).deleteEnvironment("e1");
        }

        @Test
        @DisplayName("200：列表")
        void list() {
            when(environmentService.listByProject("p1")).thenReturn(List.of(env("e1", "p1", "UAT")));
            ResponseEntity<List<Environment>> resp = controller.list("p1");
            assertThat(resp.getBody()).hasSize(1);
        }
    }

    @Nested
    @DisplayName("PUT /projects/{id}/last-environment")
    class LastEnvironment {

        @Mock private EnvironmentService environmentService;
        @Mock private ProjectService projectService;
        @InjectMocks private ProjectController controller;

        @Test
        @DisplayName("200：委托环境服务设置项目当前环境")
        void setOk() {
            when(projectService.getById("p1")).thenReturn(new Project());
            ResponseEntity<?> resp = controller.setLastEnvironment("p1", new LastEnvironmentRequest("e1"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            verify(environmentService).setProjectLastEnvironment("p1", "e1");
        }

        @Test
        @DisplayName("400：环境属于其它项目（服务抛 IllegalArgumentException）")
        void otherProject() {
            when(projectService.getById("p1")).thenReturn(new Project());
            org.mockito.Mockito.doThrow(new IllegalArgumentException("环境不存在或不属于该项目: e2"))
                    .when(environmentService).setProjectLastEnvironment("p1", "e2");
            ResponseEntity<?> resp = controller.setLastEnvironment("p1", new LastEnvironmentRequest("e2"));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        @DisplayName("200：空 environmentId → 委托清除当前环境")
        void clear() {
            when(projectService.getById("p1")).thenReturn(new Project());
            ResponseEntity<?> resp = controller.setLastEnvironment("p1", new LastEnvironmentRequest(null));
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            verify(environmentService).setProjectLastEnvironment("p1", null);
        }

        @Test
        @DisplayName("404：项目不存在时不调用环境服务")
        void projectNotFound() {
            when(projectService.getById("p9")).thenReturn(null);
            assertThat(controller.setLastEnvironment("p9", new LastEnvironmentRequest("e1")).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
            verify(environmentService, never()).setProjectLastEnvironment(any(), any());
        }
    }
}
