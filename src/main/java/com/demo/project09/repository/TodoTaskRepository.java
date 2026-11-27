package com.demo.project09.repository;

import com.demo.project09.domain.TodoTask;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TodoTaskRepository extends ListCrudRepository<TodoTask, Long> {

    // Returns a List: a keyword can match several tasks (a single result would throw on 2+ matches).
    @Query("SELECT t FROM TodoTask t WHERE LOWER(t.taskDescription) LIKE LOWER(CONCAT('%', :keyword, '%'))")
    List<TodoTask> findByTaskDescription(@Param("keyword") String keyword);
}
