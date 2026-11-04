package com.nailinai.ragent.model;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动期加载 DB 模型候选。
 *
 * <p>在 Flyway 迁移完成后执行：DB 有启用行则 reload；DB 不可达回落 env；
 * 读到 DB 行但 {@code APP_CONFIG_SECRET} 缺失/非法时抛出，让应用启动失败（fail-closed）。</p>
 */
@Component
public class ModelCandidateStartupRunner implements ApplicationRunner {

    private final ModelCandidateService modelCandidateService;

    public ModelCandidateStartupRunner(ModelCandidateService modelCandidateService) {
        this.modelCandidateService = modelCandidateService;
    }

    @Override
    public void run(ApplicationArguments args) {
        modelCandidateService.reloadAtStartup();
    }
}