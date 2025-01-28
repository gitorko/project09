package com.demo.project09.repository;

import com.demo.project09.domain.TodoTask;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TodoTaskRepository extends CrudRepository<TodoTask, Long> {

    @Query("SELECT t FROM TodoTask t WHERE t.taskDescription LIKE %:keyword% ")
    TodoTask findByTaskDescription(@Param("keyword")  String keyword);
}
