package com.example.learnweave.content.processing;

import com.example.learnweave.content.dto.SourceProcessingInput;
import com.example.learnweave.content.dto.SourceProcessingResult;

public interface SourceProcessor {
    boolean supports(String mediaType,String processorVersion);

    SourceProcessingResult process(SourceProcessingInput input);
}
