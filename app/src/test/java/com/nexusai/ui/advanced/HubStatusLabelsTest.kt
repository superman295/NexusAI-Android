package com.nexusai.ui.advanced

import com.nexusai.background.BackgroundTaskStatus
import com.nexusai.projects.ProjectType
import org.junit.Assert.assertEquals
import org.junit.Test

class HubStatusLabelsTest {
    @Test
    fun backgroundStatusesUseClearPortuguese() {
        assertEquals("em execução", HubStatusLabels.background(BackgroundTaskStatus.RUNNING))
        assertEquals("aguardando internet", HubStatusLabels.background(BackgroundTaskStatus.WAITING_NETWORK))
        assertEquals("aguardando desbloqueio", HubStatusLabels.background(BackgroundTaskStatus.WAITING_SCREEN_UNLOCK))
        assertEquals("concluída", HubStatusLabels.background(BackgroundTaskStatus.COMPLETED))
    }

    @Test
    fun genericStatusesTranslateKnownValuesAndPreserveUnknowns() {
        assertEquals("falhou", HubStatusLabels.generic("FAILED"))
        assertEquals("cancelada", HubStatusLabels.generic("cancelled"))
        assertEquals("custom-state", HubStatusLabels.generic("custom-state"))
    }

    @Test
    fun projectTypesAreReadable() {
        assertEquals("Python", HubStatusLabels.projectType(ProjectType.PYTHON))
        assertEquals("Tipo ainda não identificado", HubStatusLabels.projectType(ProjectType.CUSTOM))
    }
}
