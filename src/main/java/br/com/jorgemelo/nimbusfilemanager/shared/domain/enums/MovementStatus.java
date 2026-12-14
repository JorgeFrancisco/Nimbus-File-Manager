package br.com.jorgemelo.nimbusfilemanager.shared.domain.enums;

/**
 * How far an operation got.
 *
 * <p>
 * A status records the outcome of its own operation, never of another's. A
 * failed undo is a failed reversing movement; the movement it was trying to
 * reverse stays {@link #MOVED}. A dry run leaves a plan and never an operation,
 * so no status describes one.
 */
public enum MovementStatus {

	/** Persisted, nothing touched yet. The only state a retry may resume from. */
	PENDING,

	/** The file moved, and a fact was recorded under the reserved identity. */
	MOVED,

	/** The operation decided against an effect; {@code reason} says why. */
	SKIPPED,

	/**
	 * The operation failed without an effect. The detail belongs to
	 * {@code execution_error}, which is the authority on why; the movement carries
	 * no message of its own.
	 */
	ERROR,

	/**
	 * This operation's effect was later reversed by a different movement, under the
	 * execution that did the reversing. The fact this one produced still stands -
	 * it did happen - and the reversal is a fact of its own.
	 */
	UNDONE
}