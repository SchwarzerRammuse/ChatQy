package com.chatqy.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.auth.CurrentUser;
import com.chatqy.evaluation.EvaluationBatchResult;
import com.chatqy.evaluation.EvaluationQuestionDetail;
import com.chatqy.evaluation.EvaluationService;
import com.chatqy.evaluation.LatestEvaluationSummary;
import com.chatqy.evaluation.QuestionResult;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 管理端测试集评测接口。 */
@RestController
@RequestMapping("/api/manage/evaluation")
public class ManageEvaluationController {

    private final EvaluationService evaluationService;

    public ManageEvaluationController(EvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @GetMapping("/questions")
    public List<EvaluationQuestionDetail> listQuestions(@RequestParam(required = false) Long corpusId) {
        return evaluationService.listQuestions(corpusId);
    }

    @PostMapping("/questions")
    @ResponseStatus(HttpStatus.CREATED)
    public EvaluationQuestionDetail createQuestion(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @Valid @RequestBody CreateQuestionRequest request) {
        return evaluationService.createQuestion(
                request.corpusId(), request.question(), request.expectedChunkIds(), currentUser.id());
    }

    @PutMapping("/questions/{questionId}")
    public EvaluationQuestionDetail updateQuestion(
            @PathVariable long questionId,
            @Valid @RequestBody UpdateQuestionRequest request) {
        return evaluationService.updateQuestion(
                questionId, request.question(), request.expectedChunkIds());
    }

    @DeleteMapping("/questions/{questionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteQuestion(@PathVariable long questionId) {
        evaluationService.deleteQuestion(questionId);
    }

    @PostMapping("/questions/{questionId}/run")
    public QuestionResult runQuestion(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long questionId) {
        return evaluationService.runSingle(questionId, currentUser.id());
    }

    @PostMapping("/run")
    public EvaluationBatchResult runBatch(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @RequestBody(required = false) RunBatchRequest request) {
        List<Long> questionIds = request == null ? null : request.questionIds();
        Long corpusId = request == null ? null : request.corpusId();
        return evaluationService.runQuestions(questionIds, corpusId, currentUser.id());
    }

    @GetMapping("/latest")
    public LatestEvaluationSummary latest() {
        return evaluationService.latestSummary();
    }

    public record CreateQuestionRequest(
            @NotNull @Positive Long corpusId,
            @NotBlank String question,
            @NotEmpty List<Long> expectedChunkIds) {
    }

    public record UpdateQuestionRequest(
            @NotBlank String question,
            @NotEmpty List<Long> expectedChunkIds) {
    }

    public record RunBatchRequest(List<Long> questionIds, Long corpusId) {
    }
}