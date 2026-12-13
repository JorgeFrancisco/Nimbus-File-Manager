package br.com.jorgemelo.nimbusfilemanager.execution.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionErrorService;
import br.com.jorgemelo.nimbusfilemanager.execution.domain.enums.ExecutionErrorType;
import br.com.jorgemelo.nimbusfilemanager.execution.domain.model.ExecutionError;
import br.com.jorgemelo.nimbusfilemanager.shared.SharedPostgresIntegrationTest;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionStatus;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.Execution;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.ExecutionRepository;

/**
 * The error list an execution screen reads, against the real PostgreSQL.
 */
class ExecutionErrorRepositoryIntegrationTest extends SharedPostgresIntegrationTest {

	@Autowired
	private ExecutionRepository executionRepository;

	@Autowired
	private ExecutionErrorService executionErrorService;

	@Autowired
	private ExecutionErrorRepository executionErrorRepository;

	/**
	 * A failure with no file left to name is still a row of the run's list, next to
	 * the ones that name a file, and only the run's own errors come back.
	 */
	@Test
	void aFailureWithNoFileIsListedWithTheRunsOtherErrors(@TempDir Path tmp) {
		Execution execution = executionRepository.saveAndFlush(execution());
		Execution other = executionRepository.saveAndFlush(execution());

		Path file = tmp.resolve("a.jpg");

		executionErrorService.save(file, ExecutionErrorType.MOVE_ERROR, "could not move", execution);
		executionErrorService.saveWithoutFile(ExecutionErrorType.UNKNOWN, "item gone", execution);
		executionErrorService.saveWithoutFile(ExecutionErrorType.UNKNOWN, "another run", other);

		List<ExecutionError> errors = executionErrorRepository.findByExecutionIdOrderByCreatedAtAsc(execution.getId());

		assertThat(errors).extracting(ExecutionError::getPath, ExecutionError::getErrorMessage)
				.containsExactlyInAnyOrder(tuple(file.toString(), "could not move"), tuple(null, "item gone"));
	}

	private Execution execution() {
		return Execution.builder().executionType(ExecutionType.QUARANTINE_RESTORE).status(ExecutionStatus.RUNNING)
				.recursive(false).executeFlag(true).build();
	}
}