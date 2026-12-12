package com.cloudopshub.audit.service;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.entity.AuditLog;
import com.cloudopshub.audit.mapper.AuditLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogWriter {
	private static final Logger log = LoggerFactory.getLogger(AuditLogWriter.class);
	private final AuditLogMapper mapper;

	public AuditLogWriter(AuditLogMapper mapper) {
		this.mapper = mapper;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void append(AuditEvent event) {
		var row = AuditLog.from(event);
		try {
			if (mapper.insert(row) != 1) {
				throw new IllegalStateException("Expected one inserted audit row");
			}
		} catch (RuntimeException exception) {
			log.warn("Audit write failed tenantId={} targetId={} executionNumber={} code=AUDIT_WRITE_FAILED",
					event.tenantId(), event.targetId(), event.executionNumber());
			throw new AuditWriteException(exception);
		}
	}
}
