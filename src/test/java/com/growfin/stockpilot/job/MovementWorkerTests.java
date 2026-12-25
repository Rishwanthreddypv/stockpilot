package com.growfin.stockpilot.job;

import com.growfin.stockpilot.alert.AlertDeliveryService;
import com.growfin.stockpilot.movement.MovementProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.TransientDataAccessResourceException;

import java.util.Optional;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MovementWorkerTests {

    @Mock
    private MovementJobQueue queue;
    @Mock
    private MovementProcessor processor;
    @Mock
    private AlertDeliveryService delivery;

    @Test
    void recordsTechnicalFailureAndContinuesWithAnotherJob() {
        var worker = new MovementWorker(queue, processor, delivery, new WorkerSettings(2, 3, 1000, 30000));
        var first = new JobClaim(1L, 1);
        var second = new JobClaim(2L, 1);
        when(queue.claimNext(JobType.PROCESS_MOVEMENT)).thenReturn(Optional.of(first), Optional.of(second));
        doThrow(new TransientDataAccessResourceException("Connection lost")).when(processor).process(first);

        worker.runCycle();

        var calls = inOrder(queue, processor);
        calls.verify(queue).recoverNext(JobType.PROCESS_MOVEMENT);
        calls.verify(queue).claimNext(JobType.PROCESS_MOVEMENT);
        calls.verify(processor).process(first);
        calls.verify(queue).recordTechnicalFailure(first);
        calls.verify(queue).claimNext(JobType.PROCESS_MOVEMENT);
        calls.verify(processor).process(second);
    }
}
